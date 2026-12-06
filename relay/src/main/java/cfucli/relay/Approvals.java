package cfucli.relay;

import module java.base;

/** Leases and standing approvals, as pure functions over {@link VaultData}. One approval per key:
 *  granting again replaces it. An expired lease is simply not covering; {@link #prune} drops it. */
public final class Approvals {

    /** The longest any approval lasts (user, 2026-12-05: "infinite leases are not a good idea"). */
    public static final Duration MAX = Duration.ofDays(365);

    /** What an approval lasts when nobody says (user, 2026-12-06: "default approval cannot be 365"). */
    public static final Duration DEFAULT = Duration.ofHours(4);

    /** From this share of its time gone, a lease is marked and the person is nudged to extend it. */
    public static final double NUDGE_AT = 0.9;

    /** When an approval ends. One stored before the cap, with no end date, ends 365 days after it was given. */
    public static Instant ends(Approval a) {
        if (a.until() != null) return Instant.parse(a.until());
        return Instant.parse(a.granted()).plus(MAX);
    }

    /** Whether the approval is past {@link #NUDGE_AT} of its time (and has not yet ended). */
    public static boolean nudge(Approval a, Instant now) {
        var end = ends(a);
        if (!end.isAfter(now)) return false;
        var start = Instant.parse(a.granted());
        var total = Duration.between(start, end).toMillis();
        return total > 0 && Duration.between(start, now).toMillis() >= NUDGE_AT * total;
    }

    public static Optional<Approval> covering(VaultData d, String publicKey, Instant now) {
        return d.approvals().stream().filter(a -> a.publicKey().equals(publicKey))
                .filter(a -> ends(a).isAfter(now)).findFirst();
    }

    /** {@code lease} null: {@link #DEFAULT}; longer than {@link #MAX}: {@link #MAX}. Nothing lasts for ever. */
    public static VaultData grant(VaultData d, String publicKey, Duration lease) {
        var len = lease == null ? DEFAULT : lease.compareTo(MAX) > 0 ? MAX : lease;
        var a = new Approval(publicKey, Instant.now().plus(len).toString(), Instant.now().toString());
        return d.withApprovals(Stream.concat(d.approvals().stream().filter(x -> !x.publicKey().equals(publicKey)), Stream.of(a)).toList());
    }

    /** The same approval over again, for its own original length (granted to end), at most {@link #MAX}. */
    public static VaultData extend(VaultData d, String publicKey) {
        var a = d.approvals().stream().filter(x -> x.publicKey().equals(publicKey)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("nobody with that key has an approval to extend"));
        return grant(d, publicKey, Duration.between(Instant.parse(a.granted()), ends(a)));
    }

    public static VaultData revoke(VaultData d, String publicKey) {
        return d.withApprovals(d.approvals().stream().filter(x -> !x.publicKey().equals(publicKey)).toList());
    }

    public static VaultData prune(VaultData d, Instant now) {
        return d.withApprovals(d.approvals().stream().filter(a -> ends(a).isAfter(now)).toList());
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
