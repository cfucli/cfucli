package cfucli.relay;

import module java.base;
import module jdk.httpserver;

/** Just enough of Upstash's REST endpoint to be chosen as the fallback: it answers PING. */
final class FakeUpstashRest implements AutoCloseable {

    final HttpServer server;

    FakeUpstashRest(HttpServer server) {
        this.server = server;
    }

    static FakeUpstashRest start() throws IOException {
        var s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", x -> {
            var body = "{\"result\":\"PONG\"}".getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(200, body.length);
            try (var out = x.getResponseBody()) {
                out.write(body);
            }
        });
        s.start();
        return new FakeUpstashRest(s);
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
