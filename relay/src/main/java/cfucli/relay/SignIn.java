package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;

/** Google sign-in for a terminal program (contract: prp 000B04). Start asks the rendezvous for a
 *  link; the person opens it in any browser, even on a phone; {@link #await} polls with a secret
 *  that never appears in a URL. No port is opened on this machine. */
public final class SignIn {

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    final URI base;
    String nonce, secret;
    long pollMs = 2000;

    public SignIn(String url) {
        base = URI.create(url.endsWith("/") ? url : url + "/");
    }

    /** @return the link to open in a browser */
    public String start(String email, String machine) {
        var body = LocalWire.obj().put("machine", machine);
        if (email != null && !email.isBlank()) body.put("email", email.trim());
        var res = post("v1/auth/start", body);
        if (res.statusCode() != 200) throw new IllegalStateException("sign-in could not start: " + error(res));
        var n = LocalWire.parse(res.body());
        nonce = n.path("nonce").asText();
        secret = n.path("secret").asText();
        pollMs = Math.max(500, n.path("pollMs").asLong(2000));
        return n.path("url").asText();
    }

    /** Waits for the person to finish in the browser. */
    public Account await(Duration timeout) {
        var deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            var res = post("v1/auth/poll", LocalWire.obj().put("nonce", nonce).put("secret", secret));
            if (res.statusCode() == 200) return account(LocalWire.parse(res.body()));
            if (res.statusCode() != 202) throw new IllegalStateException("not signed in: " + error(res));
            RestTransport.sleep(Duration.ofMillis(pollMs));
        }
        throw new IllegalStateException("the sign-in was not finished within " + timeout.toMinutes() + " minutes");
    }

    Account account(JsonNode n) {
        return new Account().url(base.toString().replaceAll("/$", "")).token(n.path("token").asText())
                .email(n.path("email").asText()).userId(n.path("userId").asText())
                .machineId(n.path("machineId").asText()).machine(n.path("machine").asText())
                .picture(n.path("picture").isNull() || n.path("picture").isMissingNode() ? null : n.path("picture").asText());
    }

    HttpResponse<String> post(String path, JsonNode body) {
        var req = HttpRequest.newBuilder(base.resolve(path)).timeout(TIMEOUT)
                .header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(LocalWire.line(body))).build();
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("the rendezvous at " + base + " is not answering: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    static String error(HttpResponse<String> res) {
        try {
            return LocalWire.parse(res.body()).path("error").asText("HTTP " + res.statusCode());
        } catch (RuntimeException e) {
            return "HTTP " + res.statusCode();
        }
    }

    /** Best effort; the caller prints the link as well, for a machine with no browser. */
    public static boolean openBrowser(String url) {
        var os = System.getProperty("os.name", "").toLowerCase();
        var cmd = Platform.isWindows() ? List.of("rundll32", "url.dll,FileProtocolHandler", url)
                : os.contains("mac") ? List.of("open", url) : List.of("xdg-open", url);
        try {
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
