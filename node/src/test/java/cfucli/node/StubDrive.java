package cfucli.node;

import module java.base;
import module jdk.httpserver;

/** Google Drive's five calls, enough for the Drive route, on 127.0.0.1. Accepts only the dev
 *  access token the local Worker hands out; {@code failing} makes every call answer 500. */
final class StubDrive {

    final HttpServer server;
    final Map<String, byte[]> files = new ConcurrentHashMap<>();
    final List<String> calls = new CopyOnWriteArrayList<>();
    volatile boolean failing;

    StubDrive() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void handle(HttpExchange x) throws IOException {
        var path = x.getRequestURI().getPath();
        var m = x.getRequestMethod();
        calls.add(m + " " + path);
        var body = x.getRequestBody().readAllBytes();
        if (failing) { reply(x, 500, "{\"error\":\"stub is failing on purpose\"}"); return; }
        var authed = "Bearer dev-access".equals(x.getRequestHeaders().getFirst("authorization"));
        if (path.equals("/download")) {
            var id = x.getRequestURI().getQuery().replaceAll(".*id=([^&]+).*", "$1");
            var f = files.get(id);
            if (f == null) { reply(x, 404, "{}"); return; }
            x.getResponseHeaders().add("content-type", "application/octet-stream");
            x.sendResponseHeaders(200, f.length);
            try (var o = x.getResponseBody()) { o.write(f); }
            return;
        }
        if (!authed && !path.startsWith("/session/")) { reply(x, 401, "{\"error\":\"no token\"}"); return; }
        if (m.equals("POST") && path.equals("/upload/drive/v3/files")) {
            var id = "f" + Long.toString(System.nanoTime(), 36);
            x.getResponseHeaders().add("location", base() + "/session/" + id);
            reply(x, 200, "{}");
        } else if (m.equals("PUT") && path.startsWith("/session/")) {
            var id = path.substring("/session/".length());
            files.put(id, body);
            reply(x, 200, "{\"id\":\"" + id + "\"}");
        } else if (m.equals("POST") && path.endsWith("/permissions")) {
            reply(x, 200, "{\"role\":\"reader\"}");
        } else if (m.equals("DELETE")) {
            files.remove(path.substring(path.lastIndexOf('/') + 1));
            x.sendResponseHeaders(204, -1);
            x.close();
        } else if (m.equals("GET") && path.equals("/drive/v3/files")) {
            reply(x, 200, "{\"files\":[]}");
        } else {
            reply(x, 404, "{}");
        }
    }

    static void reply(HttpExchange x, int code, String json) throws IOException {
        var b = json.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("content-type", "application/json");
        x.sendResponseHeaders(code, b.length);
        try (var o = x.getResponseBody()) { o.write(b); }
    }

    void stop() {
        server.stop(0);
    }
}
