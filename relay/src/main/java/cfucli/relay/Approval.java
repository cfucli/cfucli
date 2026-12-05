package cfucli.relay;

/** A standing yes for one contact, by its pinned key: {@code until} an ISO-8601 instant for a
 *  lease, null for standing until revoked. Kept only inside the vault. */
public record Approval(String publicKey, String until, String granted) {}
