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
            super("a node called '" + node + "' is already running in this home");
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
        if (made.get() == null) throw new Held(node);
        return made.get();
    }

    static HomeLock open(Path path, String node) {
        FileChannel ch = null;
        try {
            ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            var l = ch.tryLock();
            if (l != null) return new HomeLock(path, ch, l);
            ch.close();
            throw new Held(node);
        } catch (OverlappingFileLockException e) {
            close(ch);
            throw new Held(node);
        } catch (IOException e) {
            close(ch);
            throw new UncheckedIOException("cannot take " + path, e);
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
