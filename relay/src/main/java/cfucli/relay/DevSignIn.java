package cfucli.relay;

import module java.base;
import module java.net.http;

/** For probes and tests against a local {@code wrangler dev --var DEV_AUTH:1}: signs the current home
 *  in without Google, so its sockets are admitted to the relay. The route answers 404 on a deployed
 *  Worker, so this cannot sign anyone in there. */
public final class DevSignIn {

    /** Keeps an account already saved for this relay; otherwise signs in as {@code email} and saves it. */
    public static Account ensure(String base, String email) {
        var host = URI.create(base).getHost();
        var have = AccountStore.load().filter(a -> Objects.equals(URI.create(a.url()).getHost(), host));
        if (have.isPresent()) return have.get();
        if (!"127.0.0.1".equals(host) && !"localhost".equals(host))
            throw new IllegalStateException("this home is not signed in to " + base + " - run cfucli login in it first");
        var home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        var real = Objects.requireNonNullElse(System.getenv("USERPROFILE"), System.getenv("HOME"));
        if (real != null && home.equals(Path.of(real).toAbsolutePath().normalize()))
            throw new IllegalStateException("refusing to save a test sign-in into the real home " + home + " - run with -Duser.home=<scratch dir>");
        var s = new SignIn(base);
        var link = s.start(email, "probe");
        var nonce = URI.create(link).getRawQuery().replace("n=", "");
        try (var http = HttpClient.newHttpClient()) {
            var res = http.send(HttpRequest.newBuilder(URI.create(base.replaceAll("/$", "") + "/v1/auth/dev?n=" + nonce + "&email="
                    + URLEncoder.encode(email, StandardCharsets.UTF_8))).GET().build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw new IllegalStateException("dev sign-in refused (is DEV_AUTH:1 set?): " + res.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        var a = s.await(Duration.ofSeconds(10));
        AccountStore.save(a);
        return a;
    }

    private DevSignIn() {}
}
