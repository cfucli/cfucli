package cfucli.node;

import module java.base;
import module java.net.http;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.*;
import cfucli.relay.*;

/** {@code cfucli drive connect}: Google's consent for drive.file, in the browser, once per machine.
 *  This end makes a throwaway P-256 key pair and sends only the public half; the rendezvous seals
 *  the refresh token to it, so what it holds while the person is in the browser is a box only this
 *  process can open. Polling reuses the sign-in poll. */
public final class DriveConnect {

    static final byte[] INFO = "cfucli drive token v1".getBytes(StandardCharsets.UTF_8);

    final Account account;
    final KeyPair pair;
    String nonce, secret;
    long pollMs = 2000;

    public DriveConnect(Account account) throws GeneralSecurityException {
        this.account = account;
        var g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        pair = g.generateKeyPair();
    }

    /** @return the link to open */
    public String start() throws IOException {
        var body = Wire.obj().put("publicKey", Base64.getUrlEncoder().withoutPadding().encodeToString(pair.getPublic().getEncoded()));
        var r = post("/v1/drive/start", body, true);
        var n = Wire.parse(r.body());
        if (r.statusCode() != 200) throw new IOException("Drive consent could not start: " + Wire.str(n, "error", "HTTP " + r.statusCode()));
        nonce = Wire.str(n, "nonce", "");
        secret = Wire.str(n, "secret", "");
        pollMs = Math.max(500, Wire.l(n, "pollMs", 2000));
        return Wire.str(n, "url", "");
    }

    /** Waits for the browser part, then keeps the refresh token in ~/cfucli/drive.json. */
    public void await(Duration timeout) throws IOException, GeneralSecurityException {
        var deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            var r = post("/v1/auth/poll", Wire.obj().put("nonce", nonce).put("secret", secret), false);
            var n = Wire.parse(r.body());
            if (r.statusCode() == 200) {
                var token = Wire.parse(new String(open(n.path("sealed")), StandardCharsets.UTF_8));
                DriveAuth.save(Wire.str(token, "refreshToken", ""), Wire.str(token, "scope", ""));
                return;
            }
            if (r.statusCode() != 202) throw new IOException("Drive was not connected: " + Wire.str(n, "error", "HTTP " + r.statusCode()));
            HostSession.sleep(Duration.ofMillis(pollMs));
        }
        throw new IOException("the consent was not finished within " + timeout.toMinutes() + " minutes");
    }

    byte[] open(com.fasterxml.jackson.databind.JsonNode sealed) throws GeneralSecurityException {
        var d = Base64.getUrlDecoder();
        var epk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(d.decode(sealed.path("epk").asText())));
        var ka = KeyAgreement.getInstance("ECDH");
        ka.init(pair.getPrivate());
        ka.doPhase(epk, true);
        var key = Hkdf.derive(ka.generateSecret(), new byte[0], INFO, 32);
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, d.decode(sealed.path("iv").asText())));
        return c.doFinal(d.decode(sealed.path("ct").asText()));
    }

    HttpResponse<String> post(String path, com.fasterxml.jackson.databind.JsonNode body, boolean auth) throws IOException {
        var b = HttpRequest.newBuilder(URI.create(account.url() + path)).timeout(Duration.ofSeconds(20))
                .header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Wire.line(body)));
        if (auth) b.header("authorization", "Bearer " + account.token());
        return DriveApi.call(b.build());
    }
}
