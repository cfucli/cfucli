package cfucli.relay;

/** The largest file the relay carries: {@code relayFileCapMb} in settings, 5 MB unless the person
 *  raised it, never above 20 MB. Everything bigger goes by wormhole or Drive. */
public final class RelayCap {

    public static final int DEFAULT_MB = 5, MAX_MB = 20;

    public static int mb(Settings s) {
        var v = s == null ? null : s.relayFileCapMb();
        if (v == null || v < 1) return DEFAULT_MB;
        return Math.min(v, MAX_MB);
    }

    public static long bytes(Settings s) {
        return mb(s) * 1024L * 1024L;
    }

    /** @return null when the value can be saved, otherwise what to tell the person */
    public static String refusal(int mb) {
        if (mb < 1) return "the relay file cap is at least 1 MB";
        if (mb > MAX_MB) return mb + " MB is above the relay's hard maximum of " + MAX_MB
                                + " MB: larger files go by wormhole or Google Drive, not through the relay";
        return null;
    }

    private RelayCap() {}
}
