package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** The asking side of VaultHandover. A trusted window that starts a window names, on that window's command line, the
 *  one node to ask ({@link #ARG}: its name, pid and process start), and right after starting it tells that node the new
 *  process is its own ({@link #started}). The new window asks that node and no other, checked to be that process before
 *  anything is sent; a node file in run/ it was not told about is never contacted (re-audit 1, N1). Nothing secret
 *  travels: the node hands the vault to the process the system names as the caller. Empty when it would not: the
 *  window then asks the passphrase. */
public final class DelegatedUnlock {

    public static final String ARG = "--vault-from=";

    /** The node named on this command line, if any. */
    public static Optional<NodeInfo> named(List<String> args) {
        for (var a : args) {
            if (!a.startsWith(ARG)) continue;
            var v = a.substring(ARG.length());
            var second = v.lastIndexOf(',');
            var first = second < 0 ? -1 : v.lastIndexOf(',', second - 1);
            if (first <= 0) return Optional.empty();
            try {
                var node = v.substring(0, first);
                return Optional.of(new NodeInfo(node, 0, Long.parseLong(v.substring(first + 1, second)), 0, NodeEndpoint.of(node),
                        Long.parseLong(v.substring(second + 1))));
            } catch (RuntimeException e) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public static String arg(NodeInfo from) {
        return ARG + from.node() + "," + from.pid() + "," + from.processStart();
    }

    /** Asks {@code from} alone to hand over its open vault. */
    public static Optional<JsonNode> ask(String self, NodeInfo from, Consumer<String> onWaiting) {
        if (from == null) return Optional.empty();
        try {
            var res = NodeCall.exchange(from, Wire.request("vaultKey", Map.of("node", self)), Duration.ofSeconds(20), onWaiting);
            return res.path("ok").asBoolean(false) ? Optional.of(res.get("result")) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Right after this window (one {@code from} trusts) started a window: names the new process to {@code from}, so it
     *  is handed the vault once. False when the node would not; the new window then asks the passphrase. */
    public static boolean started(NodeInfo from, long pid) {
        try {
            var res = NodeCall.exchange(from, Wire.request("windowStarted", Map.of("pid", pid)), Duration.ofSeconds(5), w -> {});
            return res.path("ok").asBoolean(false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private DelegatedUnlock() {}
}
