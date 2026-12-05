package cfucli.record;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** The recording store: append-only JSON lines, one file per session, and an index that is only a
 *  cache.
 *  <p>
 *  {@code sessions/<id>.jsonl} is the source of truth. Every line carries a {@code t}: "session",
 *  "event" or "job". Sessions and jobs are written again whenever they change, and the last line
 *  with a given id wins, so an update is an append and never a rewrite. {@code index.jsonl} holds
 *  the session lines of every file, so listing sessions does not read every transcript; delete it
 *  and it is rebuilt from the session files.
 *  <p>
 *  This replaced an embedded ArcadeDB. That cost a directory lock that only one process could
 *  hold, a slow start (ArcadeDB, Lucene and GraalVM's polyglot engine loaded on every node start)
 *  and most of the jar's size, for a store that is written in order and read one session at a
 *  time. A file per session does both of those natively.
 *  <p>
 *  Only the node writes here. Every method is synchronized on the store: the writes are small and
 *  already coalesced, and a forget or scrub must never interleave with an append to the same file. */
public final class Store {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String SESSION = "session", EVENT = "event", JOB = "job";

    final Path root, sessionsDir, index;
    final Map<String, Writer> open = new HashMap<>();
    final Map<String, String> jobSession = new HashMap<>();

    public Store(Path root) {
        this.root = root;
        this.sessionsDir = root.resolve("sessions");
        this.index = root.resolve("index.jsonl");
        try {
            Files.createDirectories(sessionsDir);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create the recording store at " + root, e);
        }
    }

    public Path root() {
        return root;
    }

    /** Everything one session file holds, folded: last session line, jobs by id in first-seen
     *  order, events in file order (which is sequence order, since only one recorder appends). */
    public record Content(SessionRow session, List<EventRow> events, Map<String, JobRow> jobs) {}

    // ---- writes

    public synchronized void putSession(SessionRow s) {
        var line = s.toJson().put("t", SESSION);
        append(s.sessionId(), line);
        appendTo(index, line);
    }

    public synchronized void putEvent(EventRow e) {
        append(e.sessionId(), e.toJson().put("t", EVENT));
    }

    public synchronized void putJob(JobRow j) {
        jobSession.put(j.jobId(), j.sessionId());
        append(j.sessionId(), j.toJson().put("t", JOB));
    }

    /** Removes a session's file and its index lines. Returns the number of events it held. */
    public synchronized long forget(String sessionId) {
        var events = read(sessionId).events().size();
        closeWriter(sessionId);
        try {
            Files.deleteIfExists(file(sessionId));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot delete the recording of " + sessionId, e);
        }
        jobSession.values().removeIf(sessionId::equals);
        rewriteIndex();
        return events;
    }

    /** Rewrites a session's file with every event's text masked; sessions and jobs untouched. */
    public synchronized int scrub(String sessionId) {
        var path = file(sessionId);
        if (!Files.exists(path)) return 0;
        closeWriter(sessionId);
        var count = 0;
        var out = new StringBuilder();
        for (var n : lines(path)) {
            if (EVENT.equals(n.path("t").asText())) {
                ((ObjectNode) n).put("text", Redactor.MASK).put("plain", Redactor.MASK).put("redacted", true);
                count++;
            }
            out.append(n).append('\n');
        }
        replace(path, out.toString());
        return count;
    }

    public synchronized void close() {
        for (var id : List.copyOf(open.keySet())) closeWriter(id);
    }

    // ---- reads

    public synchronized Content read(String sessionId) {
        SessionRow session = null;
        var events = new ArrayList<EventRow>();
        var jobs = new LinkedHashMap<String, JobRow>();
        var path = file(sessionId);
        if (Files.exists(path)) {
            flush(sessionId);
            for (var n : lines(path)) {
                switch (n.path("t").asText()) {
                    case SESSION -> session = SessionRow.fromJson(n);
                    case EVENT -> events.add(EventRow.fromJson(n));
                    case JOB -> jobs.put(n.path("jobId").asText(), JobRow.fromJson(n));
                    default -> {}
                }
            }
        }
        return new Content(session, events, jobs);
    }

    /** Every session, last index line per id winning. */
    public synchronized List<SessionRow> sessions() {
        if (!Files.exists(index)) rebuildIndex();
        var byId = new LinkedHashMap<String, SessionRow>();
        for (var n : lines(index)) {
            var s = SessionRow.fromJson(n);
            if (s.sessionId() != null) byId.put(s.sessionId(), s);
        }
        return new ArrayList<>(byId.values());
    }

    /** The session a job belongs to: remembered from this run's writes, else found by reading
     *  the session files once. */
    public synchronized Optional<String> sessionOfJob(String jobId) {
        var known = jobSession.get(jobId);
        if (known != null) return Optional.of(known);
        for (var s : sessions()) {
            for (var id : read(s.sessionId()).jobs().keySet()) jobSession.put(id, s.sessionId());
        }
        return Optional.ofNullable(jobSession.get(jobId));
    }

    // ---- files

    Path file(String sessionId) {
        // Session ids are our own base-32 strings; the filter only guards against a crafted one.
        return sessionsDir.resolve(sessionId.replaceAll("[^A-Za-z0-9_.-]", "_") + ".jsonl");
    }

    void append(String sessionId, ObjectNode line) {
        try {
            var w = open.get(sessionId);
            if (w == null) {
                w = Files.newBufferedWriter(file(sessionId), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                open.put(sessionId, w);
            }
            w.write(JSON.writeValueAsString(line));
            w.write('\n');
            w.flush();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write the recording of " + sessionId, e);
        }
    }

    static void appendTo(Path path, ObjectNode line) {
        try {
            Files.writeString(path, JSON.writeValueAsString(line) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write " + path, e);
        }
    }

    void flush(String sessionId) {
        var w = open.get(sessionId);
        if (w == null) return;
        try {
            w.flush();
        } catch (IOException ignored) {
        }
    }

    void closeWriter(String sessionId) {
        var w = open.remove(sessionId);
        if (w == null) return;
        try {
            w.close();
        } catch (IOException ignored) {
        }
    }

    /** A line cut short by a crash is skipped rather than failing the whole read. */
    static List<JsonNode> lines(Path path) {
        var out = new ArrayList<JsonNode>();
        if (!Files.exists(path)) return out;
        try (var r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            for (var line = r.readLine(); line != null; line = r.readLine()) {
                if (line.isBlank()) continue;
                try {
                    var n = JSON.readTree(line);
                    if (n != null && n.isObject()) out.add(n);
                } catch (IOException ignored) {
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + path, e);
        }
        return out;
    }

    void rebuildIndex() {
        var out = new StringBuilder();
        try (var files = Files.list(sessionsDir)) {
            for (var f : files.filter(p -> p.toString().endsWith(".jsonl")).sorted().toList()) {
                JsonNode last = null;
                for (var n : lines(f)) if (SESSION.equals(n.path("t").asText())) last = n;
                if (last != null) out.append(last).append('\n');
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list " + sessionsDir, e);
        }
        replace(index, out.toString());
    }

    /** The index without the sessions whose files are gone. */
    void rewriteIndex() {
        var out = new StringBuilder();
        for (var n : lines(index)) {
            var id = n.path("sessionId").asText(null);
            if (id != null && Files.exists(file(id))) out.append(n).append('\n');
        }
        replace(index, out.toString());
    }

    static void replace(Path path, String content) {
        try {
            var tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot rewrite " + path, e);
        }
    }

    // ---- json helpers for the rows

    static String str(JsonNode n, String f) {
        var v = n.get(f);
        return v == null || v.isNull() ? null : v.asText();
    }

    static Long lng(JsonNode n, String f) {
        var v = n.get(f);
        return v == null || v.isNull() ? null : v.asLong();
    }

    static Integer integer(JsonNode n, String f) {
        var v = n.get(f);
        return v == null || v.isNull() ? null : v.asInt();
    }

    static Boolean bool(JsonNode n, String f) {
        var v = n.get(f);
        return v == null || v.isNull() ? null : v.asBoolean();
    }

    static ObjectNode obj() {
        return JSON.createObjectNode();
    }

    /** ObjectNode.put with nulls left out, so a line holds only what was set. */
    static void put(ObjectNode n, String f, Object v) {
        switch (v) {
            case null -> {}
            case String s -> n.put(f, s);
            case Long l -> n.put(f, l);
            case Integer i -> n.put(f, i);
            case Boolean b -> n.put(f, b);
            default -> n.put(f, v.toString());
        }
    }
}
