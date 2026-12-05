package cfucli.relay;

/** Hide-ip: the peer never learns this machine's address, because nothing but the relay is used.
 *  Three levels, the most specific wins: this connection, then the contact, then the global
 *  {@code Settings.hideIp}; off when none is set. Hiding means no LAN direct address is announced
 *  or tried and warren is not started, since both exchange addresses. */
public final class HideIp {

    public static boolean resolve(Boolean connection, Boolean contact, Settings s) {
        if (connection != null) return connection;
        if (contact != null) return contact;
        return s != null && Boolean.TRUE.equals(s.hideIp());
    }

    /** The settings one connection runs with: {@code s} itself when nothing hides, otherwise a
     *  copy with every address-revealing path off. The node's own settings are never changed. */
    public static Settings apply(Settings s, Boolean connection, Boolean contact) {
        if (!resolve(connection, contact, s)) return s;
        var c = new Settings();
        if (s != null) for (var f : Settings.FIELDS) c.setPropertyByName(f.name(), s.getPropertyByName(f.name()));
        c.hideIp(true);
        c.lanDirect(false);
        c.warren(false);
        return c;
    }

    /** Whether these settings hide the address (the global switch, or a copy from {@link #apply}). */
    public static boolean on(Settings s) {
        return s != null && Boolean.TRUE.equals(s.hideIp());
    }

    private HideIp() {}
}
