package cfucli.relay;

/** What the vault holds, all secret or private to this machine: its long-term X25519 key pair
 *  (private PKCS#8 and public X.509, both base64). Access passwords and approvals join it as they
 *  are built. Never written anywhere but encrypted inside {@code vault.cfv}. */
public record VaultData(int version, String privateKey, String publicKey) {

    public static VaultData fresh() {
        var kp = KeyExchange.newKeyPair();
        var b64 = java.util.Base64.getEncoder();
        return new VaultData(1, b64.encodeToString(kp.getPrivate().getEncoded()), b64.encodeToString(kp.getPublic().getEncoded()));
    }
}
