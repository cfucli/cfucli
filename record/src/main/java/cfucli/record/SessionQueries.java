package cfucli.record;

import module java.base;

/** The read half. Everything an agent needs to go back over a session without reading all of it:
 *  the job index first, then a slice, a search, or one job's output.
 *  <p>
 *  Each call reads the one session file it is about; every user-facing limit is applied here,
 *  after filtering, so a limit never answers with less than the truth. */
public final class SessionQueries {

    public static final int DEFAULT_LIMIT = 500;

    public static List<SessionRow> sessions(Store db, int limit) {
        var all = db.sessions();
        all.sort(Comparator.comparing(SessionRow::startedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return cap(all, limit);
    }

    public static Optional<SessionRow> session(Store db, String sessionId) {
        return Optional.ofNullable(db.read(sessionId).session());
    }

    public static List<EventRow> events(Store db, String sessionId, Long fromSeq, Long toSeq,
                                        List<String> streams, int limit) {
        return cap(scanEvents(db, sessionId, fromSeq, toSeq, streams), limit);
    }

    public static List<EventRow> tail(Store db, String sessionId, List<String> streams, int n) {
        var rows = scanEvents(db, sessionId, null, null, streams);
        var take = Math.max(1, n);
        return rows.size() <= take ? rows : new ArrayList<>(rows.subList(rows.size() - take, rows.size()));
    }

    /** Ascending by sequence, filtered. */
    public static List<EventRow> scanEvents(Store db, String sessionId, Long fromSeq, Long toSeq,
                                            List<String> streams) {
        var wanted = streams == null || streams.isEmpty() ? null : Set.copyOf(streams);
        var rows = new ArrayList<EventRow>();
        for (var e : db.read(sessionId).events()) {
            if (wanted != null && !wanted.contains(e.stream())) continue;
            if (fromSeq != null && (e.seq() == null || e.seq() < fromSeq)) continue;
            if (toSeq != null && (e.seq() == null || e.seq() > toSeq)) continue;
            rows.add(e);
        }
        rows.sort(Comparator.comparing(EventRow::seq, Comparator.nullsFirst(Comparator.naturalOrder())));
        return rows;
    }

    public static List<JobRow> jobs(Store db, String sessionId, Integer exitCode, int limit) {
        var rows = new ArrayList<JobRow>();
        for (var j : db.read(sessionId).jobs().values()) {
            if (exitCode != null && !exitCode.equals(j.exitCode())) continue;
            rows.add(j);
        }
        rows.sort(Comparator.comparing(JobRow::startedAt, Comparator.nullsFirst(Comparator.naturalOrder())));
        return cap(rows, limit);
    }

    public static List<JobRow> failedJobs(Store db, String sessionId, int limit) {
        var rows = jobs(db, sessionId, null, 0).stream()
                .filter(j -> j.exitCode() == null || j.exitCode() != 0)
                .collect(Collectors.toCollection(ArrayList::new));
        return cap(rows, limit);
    }

    public static Optional<JobRow> job(Store db, String jobId) {
        return db.sessionOfJob(jobId).map(s -> db.read(s).jobs().get(jobId));
    }

    public static List<EventRow> jobEvents(Store db, String jobId, List<String> streams, int limit) {
        var session = db.sessionOfJob(jobId);
        if (session.isEmpty()) return new ArrayList<>();
        var wanted = streams == null || streams.isEmpty() ? null : Set.copyOf(streams);
        var rows = new ArrayList<EventRow>();
        for (var e : db.read(session.get()).events()) {
            if (jobId.equals(e.jobId()) && (wanted == null || wanted.contains(e.stream()))) rows.add(e);
        }
        rows.sort(Comparator.comparing(EventRow::seq, Comparator.nullsFirst(Comparator.naturalOrder())));
        return cap(rows, limit);
    }

    public static long nextSequence(Store db, String sessionId) {
        var max = -1L;
        for (var e : db.read(sessionId).events()) {
            if (e.seq() != null && e.seq() > max) max = e.seq();
        }
        return max + 1;
    }

    public static SessionSummary summary(Store db, String sessionId) {
        var content = db.read(sessionId);
        var s = content.session();
        var bytes = new LinkedHashMap<String, Long>();
        var counts = new LinkedHashMap<String, Long>();
        var redacted = 0L;
        var events = 0L;
        for (var e : content.events()) {
            events++;
            var stream = e.stream() == null ? "unknown" : e.stream();
            bytes.merge(stream, (long) (e.bytes() == null ? 0 : e.bytes()), Long::sum);
            counts.merge(stream, 1L, Long::sum);
            if (Boolean.TRUE.equals(e.redacted())) redacted++;
        }
        var jobs = content.jobs().values();
        var failed = jobs.stream().filter(j -> j.exitCode() != null && j.exitCode() != 0).count();
        return new SessionSummary(sessionId,
                s == null ? null : s.role(), s == null ? null : s.hostName(),
                s == null ? null : s.shell(), s == null ? null : s.transport(),
                s == null ? null : s.startedAt(), s == null ? null : s.endedAt(),
                s == null ? null : s.endReason(),
                events, jobs.size(), failed, redacted, bytes, counts);
    }

    /** A limit of zero or less means "no limit", which is how the callers ask for everything. */
    static <T> List<T> cap(List<T> rows, int limit) {
        return limit <= 0 || rows.size() <= limit ? rows : new ArrayList<>(rows.subList(0, limit));
    }

    private SessionQueries() {}
}
