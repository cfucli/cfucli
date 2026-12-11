package cfucli.node;

import module java.base;
import cfucli.relay.Home;

/** The one process that is a home's node holds an operating-system lock on run/home.lock for as long as it lives
 *  (the app, or a headless node): the operating system frees it when the process dies, however it died, and a reused
 *  pid cannot fool it. Two starts racing for the same home (two cli calls, a double-click and a cli call) cannot both
 *  win, which the check-then-act of reading the port file could not promise. Other node names of the same home (the
 *  window processes of phases still to come out, default-2 and so on) take {@code home-<name>.lock}, so they do not
 *  wait on the home's own node. Taken before the recording store is opened. */
public final class HomeLock implements AutoCloseable {

    /** Another node of this name already holds the lock. */
    public static final class Held extends RuntimeException {
        public Held(String node) {
            this(node, "");
        }

        public Held(String node, String who) {
            super("a node called '" + node + "' is already running in this home" + who);
        }
    }

    static final Map<Path, HomeLock> HELD = new ConcurrentHashMap<>();

    final Path path;
    final FileChannel channel;
    final FileLock lock;

    HomeLock(Path path, FileChannel channel, FileLock lock) {
        this.path = path;
        this.channel = channel;
        this.lock = lock;
    }

    public static Path file(String node) {
        return Home.subdir("run").resolve("default".equals(node) ? "home.lock" : "home-" + node + ".lock");
    }

    /** The lock of {@code node} in this home, or {@link Held} when another thread or process has it. */
    public static HomeLock take(String node) {
        var path = file(node).toAbsolutePath().normalize();
        var made = new AtomicReference<HomeLock>();
        // within this JVM the map decides (the OS lock cannot tell two threads apart: it throws instead), across processes the OS does
        HELD.compute(path, (p, held) -> {
            if (held != null) return held;
            made.set(open(p, node));
            return made.get();
        });
        if (made.get() == null) throw new Held(node, holder(path));
        return made.get();
    }

    static HomeLock open(Path path, String node) {
        FileChannel ch = null;
        try {
            ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.READ);
            // Only the first byte is locked: the holder writes who it is after it (a locked region cannot be read on
            // Windows), so the next one that is refused can say which program it is (review L1).
            var l = ch.tryLock(0, 1, false);
            if (l != null) {
                writeHolder(ch);
                return new HomeLock(path, ch, l);
            }
            ch.close();
            throw new Held(node, holder(path));
        } catch (OverlappingFileLockException e) {
            close(ch);
            throw new Held(node, holder(path));
        } catch (IOException e) {
            close(ch);
            throw new UncheckedIOException("cannot take " + path, e);
        }
    }

    /** The text after the locked byte: this process's pid and start time. */
    static void writeHolder(FileChannel ch) throws IOException {
        var me = ProcessHandle.current();
        var text = "pid=" + me.pid() + " start=" + me.info().startInstant().map(Instant::toEpochMilli).orElse(0L);
        ch.truncate(1);
        ch.write(java.nio.ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)), 1);
    }

    /** Who the lock file says holds it, with the program that pid really is now; empty text when it cannot be told. */
    static String holder(Path path) {
        try {
            byte[] all;
            try (var in = FileChannel.open(path, StandardOpenOption.READ)) {
                var buf = java.nio.ByteBuffer.allocate(200);
                var n = in.read(buf, 1);
                if (n <= 0) return "";
                all = new byte[n + 1];
                System.arraycopy(buf.array(), 0, all, 1, n);
            }
            if (all.length <= 1) return "";
            var text = new String(all, 1, all.length - 1, StandardCharsets.UTF_8);
            var m = java.util.regex.Pattern.compile("pid=(\\d+) start=(\\d+)").matcher(text);
            if (!m.find()) return "";
            var pid = Long.parseLong(m.group(1));
            var h = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
            var image = h.flatMap(p -> p.info().command()).orElse("a program that is no longer running");
            var live = h.flatMap(p -> p.info().startInstant()).map(Instant::toEpochMilli).orElse(-1L) == Long.parseLong(m.group(2));
            return " (held by pid " + pid + ", " + image + (live ? "" : ", which started at another time than the lock file says") + ")";
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    static void close(FileChannel ch) {
        try {
            if (ch != null) ch.close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void close() {
        if (HELD.remove(path, this)) {
            try {
                lock.release();
            } catch (IOException ignored) {
            }
            close(channel);
        }
    }
}
