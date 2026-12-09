package cfucli.relay;

import module java.base;

/** {@code keyed}: the session was started for a pinned machine's knock, and its pairing secret is 256 random bits
 *  sealed to that machine, not the stretched password; the password then opens nothing (audit M4). */
public record HostIdentity(String sessionId, String password, KeyPair keyPair, byte[] pairingSecret, boolean keyed) {

    public byte[] publicKey() {
        return KeyExchange.encode(keyPair.getPublic());
    }

    public static HostIdentity create(String sessionId, String password) {
        return new HostIdentity(sessionId, password, KeyExchange.newKeyPair(), PairingSecret.derive(password, sessionId), false);
    }

    public static HostIdentity keyed(String sessionId, String password) {
        return new HostIdentity(sessionId, password, KeyExchange.newKeyPair(), Vault.random(Pairing.SECRET_BYTES), true);
    }
}
