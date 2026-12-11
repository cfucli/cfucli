package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.SettingsStore;

/** The window runs the node, rather than talking to one.
 *  <p>
 *  It has to. A node's recording store has one writer, so only one process may
 *  hold a given node's history; and the taps the terminal reads are in-process handles on the pty
 *  and the relay link. Running the resident half here also has the effect the whole tool exists
 *  for: what claude-code sends through the cli lands in the same session the human is watching,
 *  because it is the same node. */
public final class NodeHost implements AutoCloseable {

    final String node;
    final NodeService service;
    final NodeServer server;

    final HomeLock lock;

    NodeHost(String node, NodeService service, NodeServer server, HomeLock lock) {
        this.node = node;
        this.service = service;
        this.server = server;
        this.lock = lock;
    }

    public static NodeHost open(String node) {
        return open(node, NodeInfo.WINDOW);
    }

    /** The home lock first (it decides a race), then the port file of a node that does not know the lock (an older cfucli). */
    public static NodeHost open(String node, String kind) {
        return open(node, kind, s -> {});
    }

    /** {@code beforeDoor}: runs on the new service before its endpoint opens, so the consent gate and the approver are
     *  in place from the first call that can reach it (review L3). */
    public static NodeHost open(String node, String kind, Consumer<NodeService> beforeDoor) {
        var lock = HomeLock.take(node);
        try {
            // A node of this version holds the home lock, which this process now holds: a live file that names a kind is
            // a lie (a planted file, a crashed node whose pid was reused) and is simply replaced. Only an older node, which
            // knows no lock, can hold the name with a file alone (review M3).
            var held = NodeInfo.read(node).filter(NodeInfo::processAlive).filter(i -> i.kind() == null);
            if (held.isPresent()) throw new NodeBusy(held.get());
            var service = new NodeService(node, SettingsStore.load());
            beforeDoor.accept(service);
            var server = NodeServer.start(node, service, kind);
            return new NodeHost(node, service, server, lock);
        } catch (RuntimeException | Error e) {
            lock.close();
            throw e;
        }
    }

    /** Ends whatever holds the name, then waits for the port file to go. Only ever on an explicit
     *  instruction from the human, because it ends any session that node is serving. */
    public static void evict(NodeInfo held, Duration wait) {
        try {
            new NodeClient(held.node()).call("shutdown", Map.of(), Duration.ofSeconds(10));
        } catch (RuntimeException e) {
            // a pid read from a file is ended only when it is verifiably this node (same start time, a cfucli program): review L2
            if (held.endable()) ProcessHandle.of(held.pid()).ifPresent(ProcessHandle::destroy);
        }
        var deadline = Instant.now().plus(wait);
        while (Instant.now().isBefore(deadline)) {
            if (NodeInfo.read(held.node()).filter(NodeInfo::processAlive).isEmpty()) return;
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new IllegalStateException("node '" + held.node() + "' did not stop");
    }

    /** A name nobody is using, so the window can open without arguing about it. */
    public static String freeName(String preferred) {
        if (NodeInfo.read(preferred).filter(NodeInfo::processAlive).isEmpty()) return preferred;
        for (var i = 2; i < 100; i++) {
            var candidate = preferred + "-" + i;
            if (NodeInfo.read(candidate).filter(NodeInfo::processAlive).isEmpty()) return candidate;
        }
        throw new IllegalStateException("every name from " + preferred + " to " + preferred + "-99 is in use");
    }

    public String node() {
        return node;
    }

    public NodeService service() {
        return service;
    }

    public String endpoint() {
        return server.endpoint();
    }

    @Override
    public void close() {
        try {
            server.close();
        } finally {
            lock.close();
        }
    }
}
