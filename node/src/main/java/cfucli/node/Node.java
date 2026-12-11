package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.SettingsStore;

/** The resident half, headless. Started by the cli when none is running, or by hand for a look
 *  at what it prints. */
public final class Node {

    public static void main(String[] args) {
        ProcessDacl.applyIfRelease("node");
        var name = arg(args, "--node", RecordDb.DEFAULT_NODE);
        try {
            HomeLock.take(name);
        } catch (HomeLock.Held held) {
            System.err.println("[node] " + name + " already running (" + held.getMessage() + ")");
            System.exit(3);
        }
        // the lock is ours, so a live file that names a kind is a lie; only an older node (no kind, no lock) can hold the name by its file
        var existing = NodeInfo.read(name).filter(NodeInfo::processAlive).filter(i -> i.kind() == null);
        if (existing.isPresent()) {
            System.err.println("[node] " + name + " already running at " + existing.get().endpoint()
                               + " (pid " + existing.get().pid() + ")");
            System.exit(3);
        }
        var settings = SettingsStore.load();
        var service = new NodeService(name, settings);
        var server = NodeServer.start(name, service, NodeInfo.HEADLESS);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "node-shutdown"));
        IdleTrimmer.start();
        NodeHealth.start();
        System.out.println("[node] " + name + " listening at " + server.endpoint()
                           + "  store " + RecordDb.open(name).location());
        server.awaitShutdown();
        System.out.println("[node] " + name + " stopped");
        // The relay can keep non-daemon threads that outlive a close (pty4j and JNA did too), so returning
        // from main is not the same as the process ending. A node that says stopped and stays in
        // the task manager still owns its name to anyone reading the port file. The window role
        // has the same guard for the same reason.
        System.exit(0);
    }

    static String arg(String[] args, String flag, String fallback) {
        for (var i = 0; i < args.length - 1; i++) if (flag.equals(args[i])) return args[i + 1];
        return fallback;
    }

    private Node() {}
}
