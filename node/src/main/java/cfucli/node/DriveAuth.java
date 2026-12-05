package cfucli.node;

import module java.base;
import module java.net.http;
import cfucli.relay.*;

/** This machine's Drive access: the refresh token, kept in the vault ({@link Secrets}, name {@code drive}).
 *  An access token is got from it through the rendezvous, which holds the Google client secret and
 *  keeps nothing (contract: prp 000B04, section "Drive access"). Design: prp 000H02. */
public final class DriveAuth {

    public static final String SECRET = "drive";
    static volatile String access;
    static volatile Instant expires = Instant.EPOCH;

    /** @return null when this machine can send by Drive, otherwise why not, for the route notes */
    public static String missing() {
        if (!Secrets.unlocked()) return "cfucli is locked (cfucli unlock)";
        if (AccountStore.load().isEmpty()) return "this machine is not signed in (cfucli login, then cfucli drive connect)";
        if (refreshToken() == null) return "Google Drive is not connected on this machine (cfucli drive connect)";
        return null;
    }

    static String refreshToken() {
        var t = Secrets.get(SECRET).map(m -> m.get("refreshToken")).orElse(null);
        return t == null || t.isBlank() ? null : t;
    }

    public static void save(String refreshToken, String scope) {
        Secrets.put(SECRET, Map.of("refreshToken", refreshToken, "scope", scope, "connected", Instant.now().toString()));
        access = null;
    }

    public static void forget() {
        Secrets.remove(SECRET);
        access = null;
    }

    static synchronized String accessToken() throws IOException {
        if (access != null && Instant.now().isBefore(expires.minusSeconds(60))) return access;
        var account = AccountStore.load().orElseThrow(() -> new IOException("this machine is not signed in"));
        var refresh = refreshToken();
        if (refresh == null) throw new IOException("Google Drive is not connected on this machine (cfucli drive connect)");
        var req = HttpRequest.newBuilder(URI.create(account.url() + "/v1/drive/token")).timeout(Duration.ofSeconds(20))
                .header("authorization", "Bearer " + account.token()).header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Wire.line(Wire.obj().put("refreshToken", refresh)))).build();
        var r = DriveApi.call(req);
        var n = Wire.parse(r.body() == null || r.body().isBlank() ? "{}" : r.body());
        if (r.statusCode() != 200) {
            throw new IOException("the rendezvous could not get a Drive token: " + Wire.str(n, "error", "HTTP " + r.statusCode()));
        }
        access = Wire.str(n, "accessToken", "");
        expires = Instant.now().plusSeconds(Wire.l(n, "expiresIn", 3600));
        return access;
    }

    private DriveAuth() {}
}
