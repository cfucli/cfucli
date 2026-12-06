package cfucli.node;

import module java.base;

/** A loopback port that answers every line with a refusal and does nothing else. An older cli or
 *  window reads the port from the node's file and would otherwise find no node, start a second one
 *  and overwrite the file; this way it fails at once with a reason, and never hangs. */
final class LegacyPort implements AutoCloseable {

    static final String REFUSAL = "this cfucli node needs a newer cfucli: the cli or window that sent this is older"
            + " and talks to it on a port it no longer serves. Update cfucli, or stop this node with the newer one.";

    final ServerSocket socket;

    LegacyPort(ServerSocket socket) {
        this.socket = socket;
    }

    static LegacyPort open() {
        try {
            var p = new LegacyPort(new ServerSocket(0, 8, InetAddress.getLoopbackAddress()));
            Thread.ofPlatform().name("node-legacy-port").daemon().start(p::run);
            return p;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot open the loopback port", e);
        }
    }

    int port() {
        return socket.getLocalPort();
    }

    void run() {
        while (!socket.isClosed()) {
            try (var s = socket.accept()) {
                s.setSoTimeout(2000);
                new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                var out = s.getOutputStream();
                out.write((Wire.line(Wire.fail(REFUSAL)) + "\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (IOException ignored) {
            }
        }
    }

    @Override public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
