package cfucli.relay;

import module java.base;

/** A growing wait after wrong passphrases (user, 2026-12-05), so a short passphrase cannot be tried
 *  at speed through the unlock prompt or a node verb. The first 3 wrong tries cost nothing; after
 *  that each one doubles the wait before the next may be tried: 2 s, 4 s, 8 s ... up to an hour. A
 *  right passphrase clears it. Kept in a file, so restarting a node or using another one does not
 *  reset it, and in this process as well, the larger of the two counting: deleting the file does not
 *  undo the wait (audit L3). It does nothing against someone who has copied the vault file itself:
 *  that is what the slow key derivation in {@link Vault} is for. */
public final class UnlockBackoff {

    static final int FREE = 3;
    static final long MAX_SECONDS = 3600;
    /** This process's own count and the time of its last wrong try. */
    static final long[] HERE = {0, 0};

    static Path file() {
        return Home.subdir("run").resolve("unlock-backoff.txt");
    }

    /** Refuses with the time left when a wait is due. */
    public static void check() {
        var left = secondsLeft();
        if (left > 0) throw new IllegalStateException("Too many wrong passphrases. Try again in " + human(left) + ".");
    }

    /** How long the next try still has to wait; 0 when it may be made now. */
    public static synchronized long secondsLeft() {
        var s = read();
        var wait = waitSeconds(s[0]);
        return wait == 0 ? 0 : Math.max(0, s[1] / 1000 + wait - Instant.now().getEpochSecond());
    }

    public static synchronized void failed() {
        var s = read();
        HERE[0] = s[0] + 1;
        HERE[1] = System.currentTimeMillis();
        write(HERE[0], HERE[1]);
    }

    public static synchronized void succeeded() {
        HERE[0] = 0;
        HERE[1] = 0;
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
        var disk = fromFile();
        return disk[0] >= HERE[0] ? disk : HERE.clone();
    }

    static long[] fromFile() {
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
