package cfucli.relay;

import module java.base;

/** What the vault holds, all private to this machine: its long-term X25519 key pair (private
 *  PKCS#8 and public X.509, both base64), the contacts, and the approvals given to them. Never
 *  written anywhere but encrypted inside {@code vault.cfv}. */
public record VaultData(int version, String privateKey, String publicKey, List<Contact> contacts, List<Approval> approvals) {

    public VaultData {
        contacts = contacts == null ? List.of() : List.copyOf(contacts);
        approvals = approvals == null ? List.of() : List.copyOf(approvals);
    }

    public static VaultData fresh() {
        var kp = KeyExchange.newKeyPair();
        var b64 = Base64.getEncoder();
        return new VaultData(1, b64.encodeToString(kp.getPrivate().getEncoded()), b64.encodeToString(kp.getPublic().getEncoded()), List.of(), List.of());
    }

    public VaultData withContacts(List<Contact> c) {
        return new VaultData(version, privateKey, publicKey, c, approvals);
    }

    public VaultData withApprovals(List<Approval> a) {
        return new VaultData(version, privateKey, publicKey, contacts, a);
    }
}
