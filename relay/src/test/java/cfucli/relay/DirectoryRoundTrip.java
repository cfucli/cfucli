package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;

/** Hand-run probe of the Java directory client (prp 000B04) against a Worker started with
 *  {@code --var DEV_AUTH:1}. Arg: base URL, default http://127.0.0.1:8787. */
public final class DirectoryRoundTrip {

    public static void main(String[] args) throws Exception {
        var base = args.length > 0 ? args[0] : "http://127.0.0.1:8787";
        var tag = Long.toString(System.nanoTime(), 36);
        var a = signIn(base, "pa-" + tag + "@example.org", "pa-box");
        var b = signIn(base, "pb-" + tag + "@example.org", "pb-box");
        check(a.token().length() > 30, "token issued");
        var aEvents = new LinkedBlockingQueue<JsonNode>();
        var bEvents = new LinkedBlockingQueue<JsonNode>();
        try (var da = Directory.open(a, aEvents::add); var db = Directory.open(b, bEvents::add)) {
            check(a.email().equals(da.call("whoami").path("email").asText()), "whoami");
            da.call("groupCreate", LocalWire.obj().put("name", "g-" + tag));
            var code = da.call("invite", LocalWire.obj().put("group", "g-" + tag)).path("code").asText();
            db.call("join", LocalWire.obj().put("code", code));
            var people = db.call("online").path("people");
            check(people.size() == 1 && people.get(0).path("online").asBoolean(), "B sees A online: " + people);
            da.keepAlive();
            var t0 = System.nanoTime();
            var req = db.call("request", LocalWire.obj().put("to", a.email()));
            var ring = aEvents.poll(5, TimeUnit.SECONDS);
            check(ring != null && "request".equals(ring.path("ev").asText()), "A rang: " + ring);
            check(b.email().equals(ring.path("from").asText()), "request names B");
            da.call("answer", LocalWire.obj().put("requestId", req.path("requestId").asText()).put("accept", true)
                    .put("sessionId", "123456789").put("password", "secret"));
            var reply = bEvents.poll(5, TimeUnit.SECONDS);
            check(reply != null && reply.path("accepted").asBoolean() && "123456789".equals(reply.path("sessionId").asText()), "B got the session: " + reply);
            System.out.println("request -> ring -> answer -> reply: " + (System.nanoTime() - t0) / 1_000_000 + " ms");
            try {
                db.call("request", LocalWire.obj().put("to", "nobody-" + tag + "@example.org"));
                check(false, "request to a stranger refused");
            } catch (IllegalStateException e) {
                check(e.getMessage().contains("not in any group"), "stranger refused: " + e.getMessage());
            }
            da.call("signOut");
            db.call("deleteAccount");
        }
        try {
            Directory.open(a, e -> {}).close();
            check(false, "signed-out token refused");
        } catch (IllegalStateException e) {
            check(e.getMessage().contains("cfucli login"), "signed-out token refused: " + e.getMessage());
        }
        System.out.println("ALL CHECKS PASSED");
    }

    static Account signIn(String base, String email, String machine) throws Exception {
        var s = new SignIn(base);
        var link = s.start(email, machine);
        var nonce = URI.create(link).getQuery().replace("n=", "");
        try (var http = HttpClient.newHttpClient()) {
            var res = http.send(HttpRequest.newBuilder(URI.create(base + "/v1/auth/dev?n=" + nonce + "&email=" + email)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            check(res.statusCode() == 200, "dev sign-in " + res.body());
        }
        return s.await(Duration.ofSeconds(10));
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) throw new AssertionError(what);
    }
}
