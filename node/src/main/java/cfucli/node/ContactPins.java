package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** The pinned machine keys {@link FirstContact} checks and adds to: the vault's contacts in a node, a list in a test. */
interface ContactPins {

    VaultData data();

    void change(UnaryOperator<VaultData> f);

    default Optional<Contact> byKey(String publicKey) {
        return Contacts.byKey(data(), publicKey);
    }

    default Optional<Contact> byName(String name) {
        return Contacts.find(data(), name);
    }

    default boolean verified(String publicKey) {
        return ContactTrust.verified(data(), publicKey);
    }

    /** {@code verified}: the person compared the fingerprints before this; otherwise it is marked unverified (N3). */
    default void pin(String name, String publicKey, String notes, boolean verified) {
        change(d -> {
            var added = Contacts.add(d, name, publicKey, notes);
            return verified ? ContactTrust.verify(added, publicKey) : ContactTrust.unverified(added, publicKey);
        });
    }

    default void verify(String publicKey) {
        change(d -> ContactTrust.verify(d, publicKey));
    }

    /** A free contact name for this person: their email or name, then "(2)", "(3)" for another machine of theirs. */
    default String freeName(String base) {
        if (byName(base).isEmpty()) return base;
        for (var i = 2; ; i++) {
            var suffix = " (" + i + ")";
            var n = (base.length() + suffix.length() > 64 ? base.substring(0, 64 - suffix.length()) : base) + suffix;
            if (byName(n).isEmpty()) return n;
        }
    }

    static ContactPins of(Vault v) {
        return new ContactPins() {
            public VaultData data() {
                return v.data();
            }

            public void change(UnaryOperator<VaultData> f) {
                v.change(f);
            }
        };
    }
}
