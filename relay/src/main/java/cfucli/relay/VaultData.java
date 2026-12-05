package cfucli.relay;

import module java.base;

/** What the vault holds, all private to this machine: its long-term X25519 key pair (private
 *  PKCS#8 and public X.509, both base64) and the contacts. Access passwords and approvals join it as
 *  they are built. Never written anywhere but encrypted inside {@code vault.cfv}. */
public record VaultData(int version, String privateKey, String publicKey, List<Contact> contacts) {

    public VaultData {
        contacts = contacts == null ? List.of() : List.copyOf(contacts);
    }

    public static VaultData fresh() {
        var kp = KeyExchange.newKeyPair();
        var b64 = Base64.getEncoder();
        return new VaultData(1, b64.encodeToString(kp.getPrivate().getEncoded()), b64.encodeToString(kp.getPublic().getEncoded()), List.of());
    }

    public VaultData withContacts(List<Contact> c) {
        return new VaultData(version, privateKey, publicKey, c);
    }
}
