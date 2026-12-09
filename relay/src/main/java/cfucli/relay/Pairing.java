package cfucli.relay;

import module java.base;

/** What a viewer proves to the host, and what it checks about the host, when it joins.
 *  <p>
 *  From a one-time password read aloud: the stretched password, and no host key; the host's tag is the only check,
 *  and 40 bits are what a person can read out. From a pinned machine's sealed answer (a knock): 256 random bits that
 *  nobody types, and the host's session key itself, so whoever runs the relay can neither guess the secret offline
 *  nor put a key of its own in the session's meta (audit M4). */
public record Pairing(byte[] secret, byte[] hostKey) {

    public static final int SECRET_BYTES = 32;

    public Pairing {
        if (secret == null || secret.length == 0) throw new IllegalArgumentException("a pairing needs a secret");
        if (hostKey != null) KeyExchange.decode(hostKey);
    }

    public static Pairing password(String password, String sessionId) {
        return new Pairing(PairingSecret.derive(password, sessionId), null);
    }

    /** From the two base64 fields of a sealed answer. */
    public static Pairing keyed(String secret, String hostKey) {
        var dec = Base64.getDecoder();
        var s = dec.decode(secret);
        if (s.length != SECRET_BYTES) throw new IllegalArgumentException("a sealed answer's pairing is " + SECRET_BYTES + " bytes");
        return new Pairing(s, dec.decode(hostKey));
    }

    public boolean keyed() {
        return hostKey != null;
    }
}
