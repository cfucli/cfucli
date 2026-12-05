package cfucli.record;

import module java.base;

/** Recordings do not accumulate for ever. A session's transcript is useful for days, and after
 *  that it is mostly a place for a secret to sit unnoticed. */
public final class Retention {

    public static long forget(Store db, String sessionId) {
        return db.forget(sessionId);
    }

    public static int forgetOlderThan(Store db, int days) {
        return forgetOlderThan(db, days, Set.of());
    }

    /** {@code keep} is the session or sessions running right now. A node that has been up longer
     *  than the retention window would otherwise delete the recording it is in the middle of
     *  writing, and every later answer about that session would be a lie. */
    public static int forgetOlderThan(Store db, int days, Set<String> keep) {
        var cutoff = System.currentTimeMillis() - Duration.ofDays(Math.max(0, days)).toMillis();
        var sessions = db.sessions().stream()
                .filter(s -> s.startedAt() != null && s.startedAt() < cutoff)
                .filter(s -> !keep.contains(s.sessionId())).toList();
        sessions.forEach(s -> forget(db, s.sessionId()));
        return sessions.size();
    }

    /** Drops the recorded text but keeps the shape of the session - counts, timings, exit codes.
     *  For when the transcript is sensitive but the audit trail should survive. */
    public static int scrub(Store db, String sessionId) {
        return db.scrub(sessionId);
    }

    private Retention() {}
}
