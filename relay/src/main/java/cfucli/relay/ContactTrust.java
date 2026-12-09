package cfucli.relay;

import module java.base;

/** Which contacts were pinned on a first meeting by email or name and have not been compared with the person yet
 *  (audit N3). Whoever runs the rendezvous could have put a key of its own in that first meeting, so such a contact gets
 *  one session at a time and no lease or standing approval until the person marks it verified.
 *  <p>
 *  Kept in the vault as a named entry (machine key: when it was pinned), beside the contacts rather than as a field of
 *  {@link Contact}: cfucli 0.8.6 refuses a vault whose contacts carry a field it does not know, and a person who saw
 *  their vault refuse to open could take it for broken and throw it away. A contact added by hand, its key pasted and
 *  its fingerprint compared, is never in it. */
public final class ContactTrust {

    public static final String ENTRY = "contacts-unverified";

    private ContactTrust() {}

    public static boolean verified(VaultData d, String publicKey) {
        var m = d.secrets().get(ENTRY);
        return m == null || !m.containsKey(publicKey);
    }

    /** Pinned on a first meeting, not compared yet. */
    public static VaultData unverified(VaultData d, String publicKey) {
        var m = new HashMap<>(d.secrets().getOrDefault(ENTRY, Map.of()));
        m.put(publicKey, Instant.now().toString());
        return d.withSecret(ENTRY, m);
    }

    /** Compared with the person (or added by hand, or removed): no longer marked. */
    public static VaultData verify(VaultData d, String publicKey) {
        var m = new HashMap<>(d.secrets().getOrDefault(ENTRY, Map.of()));
        if (m.remove(publicKey) == null) return d;
        return d.withSecret(ENTRY, m.isEmpty() ? null : m);
    }
}
