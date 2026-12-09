package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** The pinned machine keys {@link FirstContact} checks and adds to: the vault's contacts in a node, a list in a test. */
interface ContactPins {

    Optional<Contact> byKey(String publicKey);

    Optional<Contact> byName(String name);

    void pin(String name, String publicKey, String notes);

    static ContactPins of(Vault v) {
        return new ContactPins() {
            public Optional<Contact> byKey(String k) {
                return Contacts.byKey(v.data(), k);
            }

            public Optional<Contact> byName(String n) {
                return Contacts.find(v.data(), n);
            }

            public void pin(String n, String k, String notes) {
                v.change(d -> Contacts.add(d, n, k, notes));
            }
        };
    }
}
