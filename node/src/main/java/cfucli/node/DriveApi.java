package cfucli.node;

import module java.base;
import module java.net.http;

/** The five Drive calls the route needs, with scope drive.file: upload into the sender's own Drive,
 *  share by link, delete, sweep leftovers, and the receiver's download by link (no token there).
 *  {@code -Dcfucli.drive.base=http://127.0.0.1:port} points all of it at a stub for tests. */
final class DriveApi {

    static final String MARK = "cfucli", MARK_VALUE = "xfer";
    static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15)).build();

    static String base(String google) {
        var b = System.getProperty("cfucli.drive.base");
        return b == null ? google : b.replaceAll("/$", "") + google.replaceFirst("https://[^/]+", "");
    }

    static String api() { return base("https://www.googleapis.com/drive/v3"); }
    static String upload() { return base("https://www.googleapis.com/upload/drive/v3"); }
    static String download() { return base("https://drive.usercontent.google.com/download"); }

    static String upload(String token, String name, Path file, byte[] key) throws IOException {
        var meta = Wire.obj().put("name", name);
        meta.putObject("appProperties").put(MARK, MARK_VALUE);
        var length = DriveCrypt.sealedLength(Files.size(file));
        var start = send(HttpRequest.newBuilder(URI.create(upload() + "/files?uploadType=resumable"))
                .header("authorization", "Bearer " + token).header("content-type", "application/json; charset=UTF-8")
                .header("x-upload-content-type", "application/octet-stream")
                .header("x-upload-content-length", String.valueOf(length))
                .POST(HttpRequest.BodyPublishers.ofString(Wire.line(meta))).build(), "start the upload");
        var at = start.headers().firstValue("location").orElseThrow(() -> new IOException("Drive gave no upload location"));
        var body = HttpRequest.BodyPublishers.fromPublisher(HttpRequest.BodyPublishers.ofInputStream(() -> {
            try {
                return DriveCrypt.sealing(file, key);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }), length);
        var put = send(HttpRequest.newBuilder(URI.create(at)).timeout(Duration.ofHours(6))
                .header("content-type", "application/octet-stream").PUT(body).build(), "upload");
        return Wire.str(Wire.parse(put.body()), "id", "");
    }

    static void share(String token, String id) throws IOException {
        send(json(api() + "/files/" + id + "/permissions", token)
                .POST(HttpRequest.BodyPublishers.ofString("{\"role\":\"reader\",\"type\":\"anyone\"}")).build(), "share it by link");
    }

    static void delete(String token, String id) throws IOException {
        var r = call(HttpRequest.newBuilder(URI.create(api() + "/files/" + id)).header("authorization", "Bearer " + token)
                .DELETE().build());
        if (r.statusCode() != 204 && r.statusCode() != 200 && r.statusCode() != 404) throw failed("delete it", r);
    }

    /** Deletes every transfer file this app left in Drive more than a day ago. */
    static int sweep(String token) throws IOException {
        var cutoff = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);
        var q = "appProperties has { key='" + MARK + "' and value='" + MARK_VALUE + "' } and createdTime < '" + cutoff + "' and trashed = false";
        var r = send(HttpRequest.newBuilder(URI.create(api() + "/files?fields=files(id)&q=" + URLEncoder.encode(q, StandardCharsets.UTF_8)))
                .header("authorization", "Bearer " + token).GET().build(), "list old transfers");
        var n = 0;
        for (var f : Wire.parse(r.body()).path("files")) {
            delete(token, f.path("id").asText());
            n++;
        }
        return n;
    }

    static InputStream download(String id) throws IOException {
        var req = HttpRequest.newBuilder(URI.create(download() + "?id=" + URLEncoder.encode(id, StandardCharsets.UTF_8)
                + "&export=download&confirm=t")).timeout(Duration.ofHours(6)).GET().build();
        try {
            var r = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            var type = r.headers().firstValue("content-type").orElse("");
            if (r.statusCode() != 200 || type.startsWith("text/html")) {
                r.body().close();
                throw new IOException("Drive did not hand over the file (HTTP " + r.statusCode() + ", " + type + ")");
            }
            return r.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    static HttpRequest.Builder json(String url, String token) {
        return HttpRequest.newBuilder(URI.create(url)).header("authorization", "Bearer " + token)
                .header("content-type", "application/json");
    }

    static HttpResponse<String> send(HttpRequest req, String what) throws IOException {
        var r = call(req);
        if (r.statusCode() / 100 != 2) throw failed(what, r);
        return r;
    }

    static HttpResponse<String> call(HttpRequest req) throws IOException {
        try {
            return HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    static IOException failed(String what, HttpResponse<String> r) {
        var msg = r.body() == null ? "" : r.body().replaceAll("\\s+", " ");
        return new IOException("Drive would not " + what + " (HTTP " + r.statusCode() + ": "
                               + (msg.length() > 200 ? msg.substring(0, 200) : msg) + ")");
    }

    private DriveApi() {}
}
