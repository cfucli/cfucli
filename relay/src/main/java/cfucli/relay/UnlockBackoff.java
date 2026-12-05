package cfucli.relay;

import module java.base;

/** A growing wait after wrong passphrases (user, 2026-12-05), so a short passphrase cannot be tried
 *  at speed through the unlock prompt or a node verb. The first 3 wrong tries cost nothing; after
 *  that each one doubles the wait before the next may be tried: 2 s, 4 s, 8 s ... up to an hour. A
 *  right passphrase clears it. Kept in a file, so restarting a node or using another one does not
 *  reset it. It does nothing against someone who has copied the vault file itself: that is what the
 *  slow key derivation in {@link Vault} is for. */
public final class UnlockBackoff {

    static final int FREE = 3;
    static final long MAX_SECONDS = 3600;

    static Path file() {
        return Home.subdir("run").resolve("unlock-backoff.txt");
    }

    /** Refuses with the time left when a wait is due. */
    public static synchronized void check() {
        var s = read();
        var wait = waitSeconds(s[0]);
        if (wait == 0) return;
        var left = s[1] / 1000 + wait - Instant.now().getEpochSecond();
        if (left > 0) throw new IllegalStateException("Too many wrong passphrases. Try again in " + human(left) + ".");
    }

    public static synchronized void failed() {
        var s = read();
        write(s[0] + 1, System.currentTimeMillis());
    }

    public static synchronized void succeeded() {
        try {
            Files.deleteIfExists(file());
        } catch (IOException ignored) {
        }
    }

    static long waitSeconds(long failures) {
        if (failures < FREE) return 0;
        return Math.min(MAX_SECONDS, 1L << Math.min(30, failures - FREE + 1));
    }

    static String human(long s) {
        return s == 1 ? "1 second" : s < 90 ? s + " seconds" : (s + 59) / 60 + " minutes";
    }

    static long[] read() {
        try {
            var parts = Files.readString(file()).strip().split("\s+");
            return new long[] {Long.parseLong(parts[0]), Long.parseLong(parts[1])};
        } catch (IOException | RuntimeException e) {
            return new long[] {0, 0};
        }
    }

    static void write(long failures, long at) {
        try {
            Files.writeString(file(), failures + " " + at);
        } catch (IOException ignored) {
        }
    }

    private UnlockBackoff() {}
}
