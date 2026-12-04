package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** The node's hold on the rendezvous directory while this machine is signed in. The default node
 *  keeps the socket open (and so this machine online to its groups) whenever presence is not turned
 *  off; other nodes open it only when a verb needs it. A login or logout done by the cli is noticed
 *  from the account file, so nobody has to restart the node.
 *  <p>
 *  Replies to our own requests are kept by request id until someone waits for them, so a reply that
 *  arrives before the wait starts is not lost. */
public final class DirectoryLink implements AutoCloseable {

    static final Duration REPLY_CHECK = Duration.ofSeconds(10);

    final Settings settings;
    final boolean resident;
    final Map<String, CompletableFuture<JsonNode>> replies = new ConcurrentHashMap<>();
    final List<Consumer<JsonNode>> onRequest = new CopyOnWriteArrayList<>();
    final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r, "directory-link");
        t.setDaemon(true);
        return t;
    });

    volatile Directory dir;
    volatile long stamp = -1;
    volatile Account account;
    volatile String lastError;

    DirectoryLink(Settings settings, boolean resident) {
        this.settings = settings;
        this.resident = resident;
        timer.scheduleWithFixedDelay(this::tick, 2, Directory.KEEP_ALIVE.toSeconds(), TimeUnit.SECONDS);
    }

    public static DirectoryLink start(Settings settings, String node) {
        return new DirectoryLink(settings, "default".equals(node));
    }

    /** Called with every incoming connect request event, for a window that wants to show it. */
    public void onRequest(Consumer<JsonNode> c) {
        onRequest.add(c);
    }

    public boolean signedIn() {
        return account() != null;
    }

    public synchronized Account account() {
        var now = AccountStore.stamp();
        if (now != stamp) {
            stamp = now;
            account = AccountStore.load().orElse(null);
            // a login done by the cli also turned availability on in the file; pick that up
            if (account != null) settings.presenceAvailable(SettingsStore.load().presenceAvailable());
            drop();
        }
        return account;
    }

    boolean available() {
        return !Boolean.FALSE.equals(settings.presenceAvailable());
    }

    /** Open (or reopen) on demand. */
    public synchronized Directory directory() {
        var a = account();
        if (a == null) throw new IllegalStateException("not signed in - run: cfucli login");
        if (dir != null && dir.alive()) return dir;
        drop();
        dir = Directory.open(a, this::event);
        lastError = null;
        return dir;
    }

    void tick() {
        try {
            if (account() == null) return;
            if (!available()) {
                synchronized (this) {
                    drop();
                }
                return;
            }
            var d = dir;
            if (d != null && d.alive()) d.keepAlive();
            else if (resident) directory();
        } catch (RuntimeException e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }

    void event(JsonNode e) {
        switch (e.path("ev").asText()) {
            case "reply" -> replies.computeIfAbsent(e.path("requestId").asText(), k -> new CompletableFuture<>()).complete(e);
            case "request" -> onRequest.forEach(c -> {
                try {
                    c.accept(e);
                } catch (RuntimeException ignored) {
                }
            });
            default -> {}
        }
    }

    /** Null when nobody answered in time. The pushed reply is missed if the socket dropped just
     *  then, so between waits the reply the server keeps is asked for, on a fresh socket if need be. */
    public JsonNode awaitReply(String requestId, Duration timeout) {
        var f = replies.computeIfAbsent(requestId, k -> new CompletableFuture<>());
        var end = System.nanoTime() + timeout.toNanos();
        try {
            while (true) {
                var left = Math.min(REPLY_CHECK.toNanos(), end - System.nanoTime());
                if (left <= 0) return null;
                try {
                    return f.get(left, TimeUnit.NANOSECONDS);
                } catch (TimeoutException e) {
                    var kept = storedReply(requestId);
                    if (kept != null) return kept;
                }
            }
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } finally {
            replies.remove(requestId);
        }
    }

    JsonNode storedReply(String requestId) {
        try {
            var r = directory().call("reply", LocalWire.obj().put("requestId", requestId)).path("reply");
            return r.isObject() ? r : null;
        } catch (RuntimeException e) {
            lastError = e.getMessage();
            return null;
        }
    }

    public String lastError() {
        return lastError;
    }

    public boolean connected() {
        var d = dir;
        return d != null && d.alive();
    }

    void drop() {
        var d = dir;
        dir = null;
        if (d != null) d.close();
    }

    @Override
    public void close() {
        timer.shutdownNow();
        synchronized (this) {
            drop();
        }
    }
}
