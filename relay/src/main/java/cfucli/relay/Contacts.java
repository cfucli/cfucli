package cfucli.relay;

import module java.base;

/** The contact list's rules, as pure functions over {@link VaultData}: names are unique ignoring
 *  case, a key is pinned once, and a key must be a real X25519 public key. */
public final class Contacts {

    public static Optional<Contact> find(VaultData d, String name) {
        return d.contacts().stream().filter(c -> c.name().equalsIgnoreCase(name)).findFirst();
    }

    public static Optional<Contact> byKey(VaultData d, String publicKey) {
        return d.contacts().stream().filter(c -> c.publicKey().equals(publicKey)).findFirst();
    }

    public static Contact get(VaultData d, String name) {
        return find(d, name).orElseThrow(() -> new NoSuchElementException("no contact named " + name));
    }

    public static VaultData add(VaultData d, String name, String publicKey, String notes) {
        checkName(d, name);
        var raw = decode(publicKey);
        publicKey = Base64.getEncoder().encodeToString(raw);
        if (publicKey.equals(d.publicKey())) throw new IllegalArgumentException("that is this machine's own key");
        byKey(d, publicKey).ifPresent(c -> { throw new IllegalArgumentException("that key is already pinned as " + c.name()); });
        var c = new Contact(name, publicKey, MachineKey.fingerprint(raw), null, notes == null ? "" : notes, Instant.now().toString());
        return d.withContacts(Stream.concat(d.contacts().stream(), Stream.of(c)).toList());
    }

    public static VaultData remove(VaultData d, String name) {
        var c = get(d, name);
        return Approvals.revoke(d, c.publicKey()).withContacts(d.contacts().stream().filter(x -> x != c).toList());
    }

    public static VaultData rename(VaultData d, String name, String to) {
        var c = get(d, name);
        if (!name.equalsIgnoreCase(to)) checkName(d, to);
        return replace(d, c, c.withName(to));
    }

    public static VaultData note(VaultData d, String name, String notes) {
        var c = get(d, name);
        return replace(d, c, c.withNotes(notes == null ? "" : notes));
    }

    public static VaultData hideIp(VaultData d, String name, Boolean hide) {
        var c = get(d, name);
        return replace(d, c, c.withHideIp(hide));
    }

    static VaultData replace(VaultData d, Contact old, Contact fresh) {
        return d.withContacts(d.contacts().stream().map(c -> c == old ? fresh : c).toList());
    }

    /** A name that is safe to hand to another process as part of one argument (re-audit 2, R2-4): 1 to 64 printable
     *  characters, no quote or backslash (they change how a Windows command line splits), not starting with a dash. */
    public static boolean plainName(String name) {
        return name != null && !name.isBlank() && name.length() <= 64 && name.chars().noneMatch(Character::isISOControl)
                && name.chars().noneMatch(c -> c == '"' || c == '\\') && !name.strip().startsWith("-");
    }

    static void checkName(VaultData d, String name) {
        if (!plainName(name))
            throw new IllegalArgumentException("a contact name is 1 to 64 printable characters, without quotes or backslashes, not starting with -");
        if (find(d, name).isPresent()) throw new IllegalArgumentException("there is already a contact named " + name);
    }

    static byte[] decode(String publicKey) {
        try {
            var raw = Base64.getDecoder().decode(publicKey.strip());
            KeyExchange.decode(raw);
            return raw;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not a cfucli machine key (cfucli vault key prints one)");
        }
    }

    private Contacts() {}
}
