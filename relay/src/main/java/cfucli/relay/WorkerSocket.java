package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One WebSocket to one session's Durable Object. Requests carry an id, answers echo it, and an
 *  answer may arrive long after it was asked for - a parked read is answered by the next append,
 *  not by a timer. A socket that drops fails everything in flight with the real reason and is
 *  replaced on next use by {@link WorkerTransport}. */
final class WorkerSocket implements WebSocket.Listener {

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(25), QUIET = Duration.ofSeconds(30),
            PING_TIMEOUT = Duration.ofSeconds(12), PONG_TIMEOUT = Duration.ofSeconds(20);

    final URI uri;
    final Consumer<JsonNode> events;
    final AtomicInteger next = new AtomicInteger();
    final Map<Integer, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    final StringBuilder partial = new StringBuilder();
    final Object sendLock = new Object();

    volatile WebSocket ws;
    volatile String dead;
    volatile long lastHeard = System.nanoTime(), pingSentAt = lastHeard;

    WorkerSocket(URI uri, Consumer<JsonNode> events) {
        this.uri = uri;
        this.events = events;
    }

    static WorkerSocket open(HttpClient http, URI uri) {
        return open(http, uri, Map.of(), e -> {});
    }

    /** {@code events}: messages the server starts on its own (they carry {@code ev}, not {@code r}). */
    static WorkerSocket open(HttpClient http, URI uri, Map<String, String> headers, Consumer<JsonNode> events) {
        var s = new WorkerSocket(uri, events);
        try {
            var b = http.newWebSocketBuilder().connectTimeout(CONNECT_TIMEOUT);
            headers.forEach(b::header);
            s.ws = b.buildAsync(uri, s)
                    .get(CONNECT_TIMEOUT.toMillis() + 2000, TimeUnit.MILLISECONDS);
            return s;
        } catch (ExecutionException e) {
            var refused = refusal(e);
            if (refused != null) throw new IllegalStateException(refused, e);
            throw new IllegalStateException("cannot open " + uri + ": " + TransportFactory.rootMessage(e), e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("cannot open " + uri + ": no answer in " + CONNECT_TIMEOUT.toSeconds() + "s", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted opening " + uri, e);
        }
    }

    /** A parked read that times out cannot tell an idle session from a connection that died
     *  without a close (a NAT or a sleeping laptop drops it silently). So after a quiet spell one
     *  ping, cheap on the free plan's 20:1 billing, settles which it is; no answer marks it dead. */
    void checkQuiet() {
        if (System.nanoTime() - lastHeard < QUIET.toNanos()) return;
        if (call(LocalWire.obj().put("op", "ping"), PING_TIMEOUT) == null) fail("no answer to ping in " + PING_TIMEOUT.toSeconds() + "s");
    }

    /** The relay's refusal before the upgrade, in words: it says why on HTTP, never as a socket error. */
    static String refusal(Throwable e) {
        for (var c = e; c != null; c = c.getCause()) {
            if (c instanceof WebSocketHandshakeException h) {
                return switch (h.getResponse().statusCode()) {
                    case 401 -> "the shared relay needs you to sign in: cfucli login";
                    case 403 -> "the relay refused this machine's key (check rendezvousUrl ?key=)";
                    case 429 -> "the relay refused: your relay allowance is used up or the relay is busy today (cfucli relay usage)";
                    default -> null;
                };
            }
        }
        return null;
    }

    /** A bare text the server answers without waking up (a keep-alive), so it costs nothing. The
     *  answer is what tells a live socket from one a sleeping laptop or a NAT dropped silently. */
    void keepAlive() {
        if (pingSentAt <= lastHeard) pingSentAt = System.nanoTime();
        synchronized (sendLock) {
            ws.sendText("ping", true);
        }
    }

    boolean alive() {
        if (pingSentAt > lastHeard && System.nanoTime() - pingSentAt > PONG_TIMEOUT.toNanos()) {
            fail("no answer to keep-alive in " + PONG_TIMEOUT.toSeconds() + "s");
        }
        return dead == null && ws != null && !ws.isOutputClosed() && !ws.isInputClosed();
    }

    /** Sends and waits. Null when nothing came back within {@code timeout} - which for a parked
     *  read is the normal "nothing arrived" answer, and for anything else the caller's error. */
    JsonNode call(ObjectNode req, Duration timeout) {
        if (dead != null) throw new IllegalStateException("cloudflare socket closed: " + dead);
        var r = next.incrementAndGet();
        var answer = new CompletableFuture<JsonNode>();
        pending.put(r, answer);
        try {
            req.put("r", r);
            synchronized (sendLock) {
                ws.sendText(LocalWire.line(req), true).get(CONNECT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            }
            var res = answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!res.path("ok").asBoolean(false)) {
                throw new IllegalStateException("cloudflare " + req.path("op").asText() + ": "
                        + res.path("error").asText("refused without a reason"));
            }
            return res;
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            throw new IllegalStateException("cloudflare " + req.path("op").asText() + ": " + TransportFactory.rootMessage(e), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } finally {
            pending.remove(r);
        }
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        partial.append(data);
        lastHeard = System.nanoTime();
        if (last) {
            var text = partial.toString();
            partial.setLength(0);
            try {
                if (!"pong".equals(text)) {
                    var msg = LocalWire.parse(text);
                    if (msg.has("ev")) events.accept(msg);
                    var waiter = pending.get(msg.path("r").asInt(-1));
                    if (waiter != null) waiter.complete(msg);
                }
            } catch (RuntimeException ignored) {
                // not JSON - nothing can be waiting on it
            }
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        fail("closed by the relay (" + statusCode + (reason == null || reason.isBlank() ? "" : " " + reason) + ")");
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        fail(TransportFactory.rootMessage(error));
    }

    void fail(String reason) {
        dead = reason;
        var e = new IllegalStateException(reason);
        pending.values().forEach(f -> f.completeExceptionally(e));
    }

    void close() {
        if (dead == null) dead = "closed";
        var w = ws;
        if (w != null) {
            try {
                w.sendClose(WebSocket.NORMAL_CLOSURE, "bye").orTimeout(2, TimeUnit.SECONDS).whenComplete((x, e) -> w.abort());
            } catch (RuntimeException e) {
                w.abort();
            }
        }
    }
}
