package cfucli.node;

import module java.base;

/** Which way a file travels, and why, in words a person reads.
 *  <p>
 *  One machine: the far end copies. A private link (LAN): straight across. A small file (under
 *  {@code largeFileThresholdBytes}) goes through the relay, where it is a handful of messages and
 *  nothing is quicker. Anything bigger tries, in order: magic-wormhole, the sender's Google Drive
 *  (encrypted before upload), the shared exchange folder when both ends have one, and last the
 *  relay, only up to {@code relayFileCapMb}. A route that fails at run time falls through to the
 *  next; when none is left the person is told what was tried and why each failed.
 *  <p>
 *  Strings rather than an enum: these names go on the wire and into recordings. */
public final class FileRoute {

    public static final String SAME_MACHINE = "same-machine", RELAY = "relay", SHARED = "shared",
            DIRECT = "direct", WORMHOLE = "wormhole", DRIVE = "drive", AUTO = "auto";

    public static final long DEFAULT_THRESHOLD = 256L * 1024;

    /** @throws IllegalArgumentException when nothing fits, with the whole explanation as the message */
    public static FilePlan choose(String asked, String name, long size, RouteFacts f) {
        var via = asked == null || asked.isBlank() ? AUTO : asked.trim().toLowerCase();
        return switch (via) {
            case SAME_MACHINE -> f.sameMachine() ? plan(size, "both ends are this machine, so the far end copies it", SAME_MACHINE)
                    : refuse("--via same-machine, but the two ends are not on one machine");
            case DIRECT -> f.directLink() ? plan(size, "over the direct link because you asked for it", DIRECT)
                    : refuse("--via direct, but this session is not on a direct link right now");
            case WORMHOLE -> f.wormhole() ? plan(size, "by magic-wormhole because you asked for it", WORMHOLE)
                    : refuse("--via wormhole, but the wormhole route is switched off on this end");
            case DRIVE -> f.drive() ? plan(size, "through Google Drive because you asked for it", DRIVE)
                    : refuse("--via drive, but " + f.driveMissing());
            case SHARED -> f.bothShared() ? plan(size, "through the shared exchange folder because you asked for it", SHARED)
                    : refuse("--via shared, but " + missing(f));
            case RELAY -> size > f.relayCap() ? refuse(overCap(name, size, f.relayCap()))
                    : plan(size, "through the relay because you asked for it", RELAY);
            case AUTO -> auto(name, size, f);
            default -> refuse("unknown route '" + asked + "' - one of auto, wormhole, drive, relay, shared, same-machine, direct");
        };
    }

    static FilePlan auto(String name, long size, RouteFacts f) {
        if (f.sameMachine()) return plan(size, "both ends are this machine, so nothing is transferred", SAME_MACHINE);
        if (f.directLink()) return plan(size, "over the direct link to the other machine - no relay, no size limit", DIRECT);
        if (size <= f.threshold()) return plan(size, "through the relay - " + messages(size) + ", quicker than"
                                                      + " setting up a wormhole for something this small", RELAY);
        var order = new ArrayList<String>();
        var skipped = new ArrayList<String>();
        if (f.wormhole()) order.add(WORMHOLE); else skipped.add("wormhole is switched off");
        if (f.drive()) order.add(DRIVE); else skipped.add("Drive: " + f.driveMissing());
        if (f.bothShared()) order.add(SHARED);
        else if (size <= f.relayCap()) order.add(RELAY);
        else skipped.add("relay: " + human(size) + " is over its " + human(f.relayCap()) + " cap");
        if (order.isEmpty()) return refuse(name + " (" + human(size) + ") has no route:"
                + String.join("", skipped.stream().map(s -> System.lineSeparator() + "  - " + s).toList()));
        var why = "trying " + String.join(", then ", order)
                  + (skipped.isEmpty() ? "" : " (not " + String.join("; ", skipped) + ")");
        return plan(size, why, order.toArray(String[]::new));
    }

    static String overCap(String name, long size, long cap) {
        return name + " is " + human(size) + ", over the relay's " + human(cap) + " cap (relayFileCapMb, at most "
               + cfucli.relay.RelayCap.MAX_MB + " MB) - use --via wormhole or --via drive, or leave --via at auto";
    }

    static String missing(RouteFacts f) {
        if (!f.senderShared() && !f.receiverShared()) return "neither end has a shared exchange folder configured";
        return (f.senderShared() ? "the far end" : "this end") + " has no shared exchange folder configured";
    }

    static FilePlan plan(long size, String why, String... order) {
        return new FilePlan().why(why).size(size).candidates(List.of(order)).as(order[0]);
    }

    static FilePlan refuse(String why) {
        throw new IllegalArgumentException(why);
    }

    static String messages(long size) {
        var n = Math.max(1, (size + FileWire.CHUNK_BYTES_DEFAULT - 1) / FileWire.CHUNK_BYTES_DEFAULT);
        return n == 1 ? "one message" : n + " messages of " + human(FileWire.CHUNK_BYTES_DEFAULT);
    }

    public static String human(long n) {
        if (n < 1024) return n + "B";
        if (n < 1024 * 1024) return Math.round(n / 1024.0) + "K";
        return String.format(Locale.ROOT, "%.1fM", n / (1024.0 * 1024));
    }

    private FileRoute() {}
}
