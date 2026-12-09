package cfucli.app;

import module java.base;
import cfucli.node.NodeClient;

/** The tray's one line about this machine: who it is signed in as, whether the relay answers, and
 *  how many sessions are open. The same facts the window's rail shows, in the menu's header and
 *  the icon's tooltip. */
final class TrayStatus {

    static String line(MainWindow.Snapshot s) {
        var who = s.signedInAs();
        var head = s.queryNode() == null ? "No node running"
                : s.vaultLocked() ? "Locked: open cfucli to unlock"
                : who == null ? "Not signed in"
                : who + (s.status().path("directoryConnected").asBoolean(false) ? " · online" : " · offline");
        return head + switch (s.connections().size()) {
            case 0 -> "";
            case 1 -> " · 1 session";
            default -> " · " + s.connections().size() + " sessions";
        };
    }

    /** Straight from the nodes, for while the window is hidden and its snapshot goes stale. Never
     *  starts a node; two loopback calls at most, besides the scan. */
    static String read() {
        var nodes = NodeScan.scan();
        var q = nodes.stream().filter(n -> !"unreachable".equals(n.role())).map(NodeCard::node).findFirst().orElse(null);
        if (q == null) return line(new MainWindow.Snapshot(nodes, null, null, null, null, null, null, null, null, null, null));
        var c = new NodeClient(q).asWindow();
        var status = MainWindow.quiet(() -> c.call("status", Map.of(), MainWindow.CALL));
        var vault = status != null && MainWindow.text(status, "signedInAs") != null ? null
                : MainWindow.quiet(() -> c.call("vault", Map.of("do", "status"), MainWindow.CALL));
        return line(new MainWindow.Snapshot(nodes, q, status, null, null, null, null, null, null, vault, null));
    }

    private TrayStatus() {}
}
