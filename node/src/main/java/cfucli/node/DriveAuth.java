package cfucli.node;

import module java.base;
import module java.net.http;
import cfucli.relay.*;

/** This machine's Drive access: the refresh token in {@code ~/cfucli/drive.json}, kept only here.
 *  An access token is got from it through the rendezvous, which holds the Google client secret and
 *  keeps nothing (contract: prp 000B04, section "Drive access"). Design: prp 000H02. */
public final class DriveAuth {

    public static final String FILE = "drive.json";
    static volatile String access;
    static volatile Instant expires = Instant.EPOCH;

    public static Path path() {
        return Home.file(FILE);
    }

    /** @return null when this machine can send by Drive, otherwise why not, for the route notes */
    public static String missing() {
        if (AccountStore.load().isEmpty()) return "this machine is not signed in (cfucli login, then cfucli drive connect)";
        if (refreshToken() == null) return "Google Drive is not connected on this machine (cfucli drive connect)";
        return null;
    }

    static String refreshToken() {
        try {
            if (!Files.exists(path())) return null;
            var t = Wire.str(Wire.parse(Files.readString(path(), StandardCharsets.UTF_8)), "refreshToken", "");
            return t.isBlank() ? null : t;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static void save(String refreshToken, String scope) throws IOException {
        var n = Wire.obj().put("refreshToken", refreshToken).put("scope", scope).put("connected", Instant.now().toString());
        var tmp = path().resolveSibling(FILE + ".tmp");
        Files.writeString(tmp, n.toPrettyString(), StandardCharsets.UTF_8);
        Files.move(tmp, path(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        access = null;
    }

    public static void forget() throws IOException {
        Files.deleteIfExists(path());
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
