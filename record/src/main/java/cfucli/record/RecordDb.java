package cfucli.record;

import module java.base;
import cfucli.relay.Home;

/** The recording store of this node: {@code <home>/records/<node>}, a folder of JSON lines (see
 *  {@link Store}). One per node name, so two node processes on one machine - how the two ends are
 *  tried out locally - write to different folders. */
public final class RecordDb {

    public static final String DB_NAME = "sessions", DEFAULT_NODE = "default";

    static RecordDb instance;

    final Store store;

    private RecordDb(String node) {
        store = new Store(Home.subdir("records").resolve(DEFAULT_NODE.equals(node) ? DB_NAME : DB_NAME + "-" + node));
    }

    public static synchronized RecordDb get() {
        return open(DEFAULT_NODE);
    }

    public static synchronized RecordDb open(String node) {
        if (instance == null) instance = new RecordDb(node == null ? DEFAULT_NODE : node);
        return instance;
    }

    public static synchronized boolean isOpen() {
        return instance != null;
    }

    public Store db() {
        return store;
    }

    public Path location() {
        return store.root();
    }

    public static synchronized void shutdown() {
        var it = instance;
        instance = null;
        if (it != null) it.store.close();
    }
}
