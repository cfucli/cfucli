package cfucli.relay;

import module java.base;

/** What the vault holds, all private to this machine: its long-term X25519 key pair (private
 *  PKCS#8 and public X.509, both base64), the contacts, the approvals given to them, and named
 *  credentials ({@link Secrets}: the sign-in, the Drive token). Never written anywhere but
 *  encrypted inside {@code vault.cfv}. */
public record VaultData(int version, String privateKey, String publicKey, List<Contact> contacts, List<Approval> approvals,
                        Map<String, Map<String, String>> secrets) {

    public VaultData {
        contacts = contacts == null ? List.of() : List.copyOf(contacts);
        approvals = approvals == null ? List.of() : List.copyOf(approvals);
        secrets = secrets == null ? Map.of() : Map.copyOf(secrets);
    }

    public static VaultData fresh() {
        var kp = KeyExchange.newKeyPair();
        var b64 = Base64.getEncoder();
        return new VaultData(1, b64.encodeToString(kp.getPrivate().getEncoded()), b64.encodeToString(kp.getPublic().getEncoded()),
                List.of(), List.of(), Map.of());
    }

    public VaultData withContacts(List<Contact> c) {
        return new VaultData(version, privateKey, publicKey, c, approvals, secrets);
    }

    public VaultData withApprovals(List<Approval> a) {
        return new VaultData(version, privateKey, publicKey, contacts, a, secrets);
    }

    public VaultData withSecret(String name, Map<String, String> value) {
        var m = new HashMap<>(secrets);
        if (value == null) m.remove(name); else m.put(name, Map.copyOf(value));
        return new VaultData(version, privateKey, publicKey, contacts, approvals, m);
    }
}
