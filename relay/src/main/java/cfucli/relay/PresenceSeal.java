package cfucli.relay;

import module java.base;

/** The answer to an anonymous request on Upstash ({@link Presence}), sealed to the one-time X25519 key
 *  the requester put in the reply's hash before asking: whoever else reads the relay sees neither the
 *  session id nor the password (PRP 000W, item 36). Each seal has a fresh key of its own ({@code epk});
 *  the AES-GCM key is HKDF over the agreement, salted with the request id, which is also the AAD. */
final class PresenceSeal {

    static final byte[] INFO = "cfucli-presence-reply-v1".getBytes(StandardCharsets.UTF_8);

    static String publicText(PublicKey k) {
        return Base64.getEncoder().encodeToString(KeyExchange.encode(k));
    }

    static Map<String, String> seal(String requesterKey, String requestId, String sessionId, String password) {
        try {
            var eph = KeyExchange.newKeyPair();
            var aes = key(KeyExchange.agree(eph.getPrivate(), KeyExchange.decode(Base64.getDecoder().decode(requesterKey))), requestId);
            var nonce = Vault.random(Vault.NONCE);
            var plain = Vault.JSON.writeValueAsBytes(Map.of("sessionId", sessionId, "password", password));
            var enc = Base64.getEncoder();
            return Map.of("epk", publicText(eph.getPublic()), "nonce", enc.encodeToString(nonce),
                    "box", enc.encodeToString(cipher(Cipher.ENCRYPT_MODE, aes, nonce, requestId).doFinal(plain)));
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot seal the reply: " + e.getMessage(), e);
        }
    }

    static Presence.Reply open(PrivateKey own, String requestId, Map<String, String> fields) {
        try {
            var dec = Base64.getDecoder();
            var aes = key(KeyExchange.agree(own, KeyExchange.decode(dec.decode(fields.get("epk")))), requestId);
            var plain = cipher(Cipher.DECRYPT_MODE, aes, dec.decode(fields.get("nonce")), requestId).doFinal(dec.decode(fields.get("box")));
            var n = Vault.JSON.readTree(plain);
            return new Presence.Reply(true, null, n.path("sessionId").asText(), n.path("password").asText());
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            throw new SecurityException("the answer on the relay does not open with this request's key: " + e.getMessage(), e);
        }
    }

    static byte[] key(byte[] shared, String requestId) {
        return Hkdf.derive(shared, requestId.getBytes(StandardCharsets.UTF_8), INFO, 32);
    }

    static Cipher cipher(int mode, byte[] key, byte[] nonce, String requestId) throws GeneralSecurityException {
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(requestId.getBytes(StandardCharsets.UTF_8));
        return c;
    }

    private PresenceSeal() {}
}
