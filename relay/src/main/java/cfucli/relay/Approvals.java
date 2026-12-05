package cfucli.relay;

import module java.base;

/** Leases and standing approvals, as pure functions over {@link VaultData}. One approval per key:
 *  granting again replaces it. An expired lease is simply not covering; {@link #prune} drops it. */
public final class Approvals {

    public static Optional<Approval> covering(VaultData d, String publicKey, Instant now) {
        return d.approvals().stream().filter(a -> a.publicKey().equals(publicKey))
                .filter(a -> a.until() == null || Instant.parse(a.until()).isAfter(now)).findFirst();
    }

    /** {@code lease} null: standing until revoked. */
    public static VaultData grant(VaultData d, String publicKey, Duration lease) {
        var a = new Approval(publicKey, lease == null ? null : Instant.now().plus(lease).toString(), Instant.now().toString());
        return d.withApprovals(Stream.concat(d.approvals().stream().filter(x -> !x.publicKey().equals(publicKey)), Stream.of(a)).toList());
    }

    public static VaultData revoke(VaultData d, String publicKey) {
        return d.withApprovals(d.approvals().stream().filter(x -> !x.publicKey().equals(publicKey)).toList());
    }

    public static VaultData prune(VaultData d, Instant now) {
        return d.withApprovals(d.approvals().stream().filter(a -> a.until() == null || Instant.parse(a.until()).isAfter(now)).toList());
    }

    /** "8h", "30m", "7d", "2w". */
    public static Duration parse(String s) {
        var m = Pattern.compile("([0-9]+)([mhdw])").matcher(s == null ? "" : s.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) throw new IllegalArgumentException("a lease is like 30m, 8h, 7d or 2w");
        var n = Long.parseLong(m.group(1));
        return switch (m.group(2)) {
            case "m" -> Duration.ofMinutes(n);
            case "h" -> Duration.ofHours(n);
            case "d" -> Duration.ofDays(n);
            default -> Duration.ofDays(7 * n);
        };
    }

    private Approvals() {}
}
