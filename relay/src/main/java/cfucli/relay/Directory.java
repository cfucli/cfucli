package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** This machine's socket to the rendezvous directory (contract: prp 000B04): groups, who is online,
 *  connect requests. Holding it open is what makes this machine "online" to its groups. Messages the
 *  server starts on its own (an incoming request, a reply to ours) go to {@code events}. */
public final class Directory implements AutoCloseable {

    public static final Duration CALL_TIMEOUT = Duration.ofSeconds(15), KEEP_ALIVE = Duration.ofSeconds(20);

    final HttpClient http;
    final WorkerSocket socket;
    final Account account;

    Directory(HttpClient http, WorkerSocket socket, Account account) {
        this.http = http;
        this.socket = socket;
        this.account = account;
    }

    public static Directory open(Account a, Consumer<JsonNode> events) {
        var http = HttpClient.newBuilder().connectTimeout(WorkerSocket.CONNECT_TIMEOUT).build();
        var base = URI.create(a.url().endsWith("/") ? a.url() : a.url() + "/").resolve("v1/me");
        var ws = URI.create(("https".equalsIgnoreCase(base.getScheme()) ? "wss" : "ws") + base.toString().substring(base.getScheme().length()));
        try {
            return new Directory(http, WorkerSocket.open(http, ws, Map.of("Authorization", "Bearer " + a.token()), events), a);
        } catch (RuntimeException e) {
            http.close();
            if (refused(e)) throw new IllegalStateException("the rendezvous no longer knows this machine (signed out"
                    + " elsewhere, or the account was deleted) - sign in again with: cfucli login", e);
            throw e;
        }
    }

    static boolean refused(Throwable e) {
        for (var c = e; c != null; c = c.getCause()) {
            if (c instanceof WebSocketHandshakeException h && h.getResponse().statusCode() == 401) return true;
        }
        return false;
    }

    public Account account() {
        return account;
    }

    public boolean alive() {
        return socket.alive();
    }

    public void keepAlive() {
        socket.keepAlive();
    }

    public JsonNode call(String op, ObjectNode args) {
        var req = (args == null ? LocalWire.obj() : args.deepCopy()).put("op", op);
        var res = socket.call(req, CALL_TIMEOUT);
        if (res == null) {
            socket.fail("no answer to " + op + " in " + CALL_TIMEOUT.toSeconds() + "s");
            throw new IllegalStateException("the rendezvous did not answer " + op + " in " + CALL_TIMEOUT.toSeconds() + "s");
        }
        if (res instanceof ObjectNode o) o.remove(List.of("r", "ok"));
        return res;
    }

    public JsonNode call(String op) {
        return call(op, null);
    }

    @Override
    public void close() {
        socket.close();
        http.close();
    }
}
