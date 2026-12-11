package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.ObjectMapper;
import cfucli.relay.Home;

/** Where a running node listens. Same shape as proj's daemon: a small file the client reads, so
 *  the cli needs no configuration and no discovery protocol. {@code endpoint} is the user-only
 *  pipe or socket every call goes through; {@code port} only answers older clients with a refusal.
 *  A file with no endpoint was written by an older node. {@code processStart} (epoch ms, as the OS
 *  reports it) lets a client tell the node from a later process that got its pid (NodePeer). */
public record NodeInfo(String node, int port, long pid, long startedAt, String endpoint, long processStart, String kind) {

    /** The node inside the cfucli app, the one a cli starts where there is no app, and the node of a session window process (a share or connect window). A file without it is from an older cfucli. */
    public static final String APP = "app", HEADLESS = "headless", WINDOW = "window";

    static final ObjectMapper JSON = new ObjectMapper();

    public NodeInfo(String node, int port, long pid, long startedAt, String endpoint, long processStart) {
        this(node, port, pid, startedAt, endpoint, processStart, null);
    }

    public static Path path(String node) {
        return Home.subdir("run").resolve("node-" + node + ".json");
    }

    /** Written via a temp file and an atomic rename. A reader polls for this file appearing, so a
     *  plain write races it: the path exists from the moment it is created, and a read landing in
     *  that window sees an empty or half-written file. */
    public void write() {
        var target = path(node);
        var tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            var m = new LinkedHashMap<String, Object>(Map.of(
                    "node", node, "port", port, "pid", pid, "startedAt", startedAt, "endpoint", endpoint, "processStart", processStart));
            if (kind != null) m.put("kind", kind);
            JSON.writeValue(tmp.toFile(), m);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Optional<NodeInfo> read(String node) {
        var p = path(node);
        if (!Files.exists(p)) return Optional.empty();
        try {
            var m = JSON.readTree(p.toFile());
            // An empty file parses to a MissingNode rather than throwing, and get() on that returns
            // null - so an unguarded dereference here is an NPE, not a caught IOException.
            if (m == null || !m.hasNonNull("pid")) return Optional.empty();
            return Optional.of(new NodeInfo(node, m.path("port").asInt(0), m.get("pid").asLong(),
                    m.path("startedAt").asLong(0L), m.hasNonNull("endpoint") ? m.get("endpoint").asText() : null, m.path("processStart").asLong(0L), m.hasNonNull("kind") ? m.get("kind").asText() : null));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public static void remove(String node) {
        try {
            Files.deleteIfExists(path(node));
        } catch (IOException ignored) {
        }
    }

    static long ownStart() {
        return ProcessHandle.current().info().startInstant().map(Instant::toEpochMilli).orElse(0L);
    }

    public boolean isApp() {
        return APP.equals(kind);
    }

    public boolean processAlive() {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    /** True only when the process at this pid is the one the node file was written by (same start time) and its program or
     *  command line names cfucli. A pid read from a plain file may name anything by now, so nothing is ended on the file
     *  alone (review L2). Unknown details (the OS gave none) count as no. */
    public boolean endable() {
        return ProcessHandle.of(pid).map(ProcessHandle::info).map(i -> endable(i, processStart)).orElse(false);
    }

    public static boolean endable(ProcessHandle.Info info, long processStart) {
        if (processStart == 0 || info.startInstant().map(Instant::toEpochMilli).orElse(-1L) != processStart) return false;
        var text = new StringBuilder(info.command().orElse(""));
        info.arguments().ifPresent(a -> text.append(' ').append(String.join(" ", a)));
        info.commandLine().ifPresent(c -> text.append(' ').append(c));
        return text.toString().toLowerCase(Locale.ROOT).contains("cfucli");
    }

    /** Written by a node from before the user-only endpoint (cfucli 0.6 and earlier). */
    public boolean older() {
        return endpoint == null;
    }
}
