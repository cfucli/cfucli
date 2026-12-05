package cfucli.relay;

import module java.base;

/** This machine's long-term key: the public half is what a contact pins, the private half never
 *  leaves the unlocked vault in the node's memory. */
public record MachineKey(KeyPair keyPair) {

    public static MachineKey of(VaultData d) {
        try {
            var dec = Base64.getDecoder();
            var kf = KeyFactory.getInstance(KeyExchange.AGREEMENT);
            var priv = kf.generatePrivate(new PKCS8EncodedKeySpec(dec.decode(d.privateKey())));
            return new MachineKey(new KeyPair(KeyExchange.decode(dec.decode(d.publicKey())), priv));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("the vault's machine key does not load", e);
        }
    }

    public byte[] publicKey() {
        return KeyExchange.encode(keyPair.getPublic());
    }

    public String publicKeyText() {
        return Base64.getEncoder().encodeToString(publicKey());
    }

    /** Short enough to read aloud and compare on a call: 80 bits of SHA-256, five groups of four. */
    public static String fingerprint(byte[] publicKey) {
        try {
            var hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(publicKey), 0, 10);
            return String.join("-", hex.split("(?<=\\G.{4})"));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String fingerprint() {
        return fingerprint(publicKey());
    }
}
