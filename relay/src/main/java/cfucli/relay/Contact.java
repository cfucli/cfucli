package cfucli.relay;

/** Someone whose machine key this user pinned. Kept only inside the vault. {@code hideIp}: true or
 *  false overrides the global setting for connections with this contact; null leaves it to the
 *  global setting. {@code added} is an ISO-8601 UTC instant. */
public record Contact(String name, String publicKey, String fingerprint, Boolean hideIp, String notes, String added) {

    public Contact withName(String n) { return new Contact(n, publicKey, fingerprint, hideIp, notes, added); }

    public Contact withNotes(String n) { return new Contact(name, publicKey, fingerprint, hideIp, n, added); }

    public Contact withHideIp(Boolean h) { return new Contact(name, publicKey, fingerprint, h, notes, added); }
}
