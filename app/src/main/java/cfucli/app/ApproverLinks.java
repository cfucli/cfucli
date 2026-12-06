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

    void start() {
        if (started.compareAndSet(false, true)) Thread.ofPlatform().name("approver-links").daemon().start(this::watch);
    }

    void watch() {
        while (true) {
            try (var files = Files.list(Home.subdir("run"))) {
                files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("node-") && n.endsWith(".json"))
                        .map(n -> n.substring(5, n.length() - 5))
                        .filter(n -> NodeInfo.read(n).filter(NodeInfo::processAlive).isPresent())
                        .forEach(n -> links.computeIfAbsent(n, name -> {
                            var l = new ApproverLink(() -> name);
                            l.start();
                            return l;
                        }));
            } catch (IOException | RuntimeException ignored) {
            }
            try {
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    boolean connectedTo(String node) {
        var l = links.get(node);
        return l != null && l.connected();
    }
}
