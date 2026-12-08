package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** The Cloudflare relay: our own Worker, one Durable Object per session, spoken to over one
 *  WebSocket per session id. The ops are the same append-only streams and meta hashes the Upstash
 *  transports serve, so everything above the seam is unchanged. The contract is
 *  prp/11-prp.02.worker-protocol.md.
 *  <p>
 *  Reads are pushed, not polled: a read with nothing to return parks on the server and is answered
 *  by the next append. The server keeps no timer for it, so the giving up after {@code block} is
 *  done here. */
public final class WorkerTransport implements RelayTransport {

    public static final Duration CALL_TIMEOUT = Duration.ofSeconds(15), HEALTH_TIMEOUT = Duration.ofSeconds(20),
            POLL = Duration.ofSeconds(1), READ_SLACK = Duration.ofSeconds(2);

    public static final String PHASE_2 = "on the Cloudflare relay, presence and connect requests are for signed-in machines"
            + " - run: cfucli login";

    final HttpClient http;
    final URI base;
    /** {@code ?key=} of a self-hosted relay address, or null: then the signed-in machine's token is sent. */
    final String key;
    final Supplier<Optional<String>> token;
    final Map<String, WorkerSocket> sockets = new ConcurrentHashMap<>();

    volatile boolean closed;

    WorkerTransport(HttpClient http, URI base, String key, Supplier<Optional<String>> token) {
        this.http = http;
        this.base = base;
        this.key = key;
        this.token = token;
    }

    /** The token of this machine's sign-in, sent only to the relay it signed in to. */
    public static WorkerTransport open(String url) {
        var host = URI.create(url).getHost();
        return open(url, () -> AccountStore.load().filter(a -> Objects.equals(URI.create(a.url()).getHost(), host)).map(Account::token));
    }

    public static WorkerTransport open(String url, Supplier<Optional<String>> token) {
        var http = HttpClient.newBuilder().connectTimeout(WorkerSocket.CONNECT_TIMEOUT).build();
        var u = URI.create(url.trim());
        var q = u.getRawQuery();
        var key = q != null && q.startsWith("key=") ? q.substring(4) : null;
        var plain = u.getScheme() + "://" + u.getRawAuthority() + (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath());
        return new WorkerTransport(http, URI.create(plain.endsWith("/") ? plain : plain + "/"), key, token);
    }

    /** Whether this transport can be admitted at all: a key, or a signed-in machine. */
    public boolean admissible() {
        return key != null || token.get().isPresent();
    }

    @Override
    public String name() {
        return "cloudflare";
    }

    @Override
    public Duration pollInterval() {
        return POLL;
    }

    @Override
    public String append(String stream, byte[] payload, long maxLen) {
        var req = op("append").put("stream", stream).put("payload", LocalWire.b64(payload == null ? new byte[0] : payload))
                .put("maxLen", maxLen);
        return call(stream, req).path("id").asText();
    }

    @Override
    public List<StreamRecord> read(String stream, String fromId, int count, Duration block) {
        var blockMs = block == null ? 0 : block.toMillis();
        var req = op("read").put("stream", stream).put("from", fromId == null ? FIRST_ID : fromId)
                .put("count", count).put("blockMs", blockMs);
        var s = socket(stream);
        var res = s.call(req, blockMs > 0 ? Duration.ofMillis(blockMs).plus(READ_SLACK) : CALL_TIMEOUT);
        if (res == null && blockMs == 0) throw timeout(s, "read");
        if (res == null) s.checkQuiet();
        var out = new ArrayList<StreamRecord>();
        if (res != null) for (var r : res.path("records")) {
            out.add(new StreamRecord(r.path("id").asText(), LocalWire.unb64(r.path("payload").asText())));
        }
        return out;
    }

    @Override
    public String lastId(String stream) {
        return call(stream, op("lastId").put("stream", stream)).path("id").asText(FIRST_ID);
    }

    @Override
    public void trim(String stream, String minId) {
        call(stream, op("trim").put("stream", stream).put("minId", minId));
    }

    @Override
    public void putMeta(String key, Map<String, String> fields, Duration ttl) {
        var req = op("putMeta").put("key", key);
        var f = req.putObject("fields");
        fields.forEach(f::put);
        if (ttl != null) req.put("ttlMs", ttl.toMillis());
        call(key, req);
    }

    @Override
    public Map<String, String> getMeta(String key) {
        return LocalWire.fields(call(key, op("getMeta").put("key", key)).get("fields"));
    }

    /** Expiry on the Worker follows the sockets, not the key - see rule 6 of the contract - so a
     *  touch would cost a billed message and change nothing. Only the key is checked. */
    @Override
    public void touch(String key, Duration ttl) {
        sessionOf(key);
    }

    @Override
    public long ttl(String key) {
        return call(key, op("ttl").put("key", key)).path("ttl").asLong(-2);
    }

    @Override
    public void delete(String... keys) {
        var bySession = new LinkedHashMap<String, List<String>>();
        for (var k : keys) bySession.computeIfAbsent(sessionOf(k), x -> new ArrayList<>()).add(k);
        bySession.forEach((sid, ks) -> {
            var req = op("delete");
            ks.forEach(req.putArray("keys")::add);
            call(socketFor(sid), req, CALL_TIMEOUT);
        });
    }

    /** The Worker's own health endpoint - a plain GET, so it needs no session and opens no socket. */
    @Override
    public void ping() {
        try {
            var req = HttpRequest.newBuilder(base.resolve("health")).timeout(HEALTH_TIMEOUT).GET().build();
            var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) throw new IllegalStateException("health answered HTTP " + res.statusCode());
            var body = LocalWire.parse(res.body());
            if (!body.path("ok").asBoolean(false) || !"cfucli-relay".equals(body.path("service").asText())) {
                throw new IllegalStateException("health answered " + res.body());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cloudflare relay at " + base + " not answering: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    JsonNode call(String key, ObjectNode req) {
        return call(socket(key), req, CALL_TIMEOUT);
    }

    JsonNode call(WorkerSocket s, ObjectNode req, Duration timeout) {
        var res = s.call(req, timeout);
        if (res == null) throw timeout(s, req.path("op").asText());
        return res;
    }

    WorkerSocket socket(String key) {
        return socketFor(sessionOf(key));
    }

    /** Lazily, one per session, and a dead one is replaced rather than retried - the reason it
     *  died has already been handed to whoever was waiting on it. */
    WorkerSocket socketFor(String sid) {
        if (closed) throw new IllegalStateException("this cloudflare transport is closed");
        var s = sockets.compute(sid, (k, old) -> {
            if (old != null && old.alive()) return old;
            if (old != null) old.close();
            var t = key == null ? token.get() : Optional.<String>empty();
            return WorkerSocket.open(http, wsUri(sid), t.map(v -> Map.of("Authorization", "Bearer " + v)).orElse(Map.of()), e -> {});
        });
        if (closed) s.close();
        return s;
    }

    URI wsUri(String sid) {
        var scheme = "https".equalsIgnoreCase(base.getScheme()) ? "wss" : "ws";
        var u = base.resolve("v1/s/" + sid);
        return URI.create(scheme + u.toString().substring(u.getScheme().length()) + (key == null ? "" : "?key=" + key));
    }

    /** {@code ucli:s:<sid>}, {@code ucli:x:<sid>:<dir>}, {@code ucli:n:<sid>:<dir>} belong to a
     *  session; anything else is a global key: on this relay those go through the signed-in directory instead. */
    static String sessionOf(String key) {
        var p = key.split(":");
        var scoped = p.length >= 3 && Channels.NS.equals(p[0])
                     && ("s".equals(p[1]) && p.length == 3 || ("x".equals(p[1]) || "n".equals(p[1])) && p.length == 4);
        if (!scoped) throw new UnsupportedOperationException(PHASE_2);
        return p[2];
    }

    static ObjectNode op(String name) {
        return LocalWire.obj().put("op", name);
    }

    /** An unanswered call means the socket can no longer be trusted, so it is marked dead and the
     *  next use opens a fresh one. */
    IllegalStateException timeout(WorkerSocket s, String op) {
        var why = "cloudflare " + op + ": no answer from " + base + " in " + CALL_TIMEOUT.toSeconds() + "s";
        s.fail(why);
        return new IllegalStateException(why);
    }

    @Override
    public void close() {
        closed = true;
        sockets.values().forEach(WorkerSocket::close);
        sockets.clear();
        http.close();
    }
}
