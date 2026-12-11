package cfucli.app;

import module java.base;
import cfucli.node.NodeInfo;
import cfucli.relay.Home;

/** One approver link for every node running in this home: the main window approves for each node
 *  that trusts it (it proved the passphrase there, or the node got the vault from one that did). A
 *  node that does not trust it refuses the link, which is tried again every few seconds. */
final class ApproverLinks {

    final Map<String, ApproverLink> links = new ConcurrentHashMap<>();
    final AtomicBoolean started = new AtomicBoolean();

    volatile Thread watcher;

    void start() {
        if (started.compareAndSet(false, true)) watcher = Thread.ofPlatform().name("approver-links").daemon().start(this::watch);
    }

    /** The window was just let in: look for nodes and link to them now, so a contact knocking at this moment is asked
     *  here instead of being refused for want of a window. */
    void kick() {
        var w = watcher;
        if (w != null) java.util.concurrent.locks.LockSupport.unpark(w);
        links.values().forEach(ApproverLink::kick);
    }

    void watch() {
        while (true) {
            try (var files = Files.list(Home.subdir("run"))) {
                files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("node-") && n.endsWith(".json"))
                        .map(n -> n.substring(5, n.length() - 5))
                        .filter(n -> !AppNode.isMain(n) && NodeInfo.read(n).filter(NodeInfo::processAlive).isPresent())
                        .forEach(n -> links.computeIfAbsent(n, name -> {
                            var l = new ApproverLink(() -> name);
                            l.start();
                            return l;
                        }));
            } catch (IOException | RuntimeException ignored) {
            }
            java.util.concurrent.locks.LockSupport.parkNanos(3_000_000_000L);
            if (Thread.interrupted()) return;
        }
    }

    boolean connectedTo(String node) {
        var l = links.get(node);
        return l != null && l.connected();
    }
}
