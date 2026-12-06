package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Home;

/** The asking side of VaultHandover: every other node of this home that is running, in turn, is
 *  asked to hand over its open vault; the human approves in that node's window. Empty when none
 *  could (all locked, no window, refused): the caller then asks the passphrase as before. */
public final class DelegatedUnlock {

    public static Optional<JsonNode> ask(String self, Consumer<String> onWaiting) {
        List<NodeInfo> others;
        try (var files = Files.list(Home.subdir("run"))) {
            others = files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("node-") && n.endsWith(".json"))
                    .map(n -> n.substring(5, n.length() - 5)).filter(n -> !n.equals(self))
                    .flatMap(n -> NodeInfo.read(n).stream()).filter(i -> i.processAlive() && !i.older()).toList();
        } catch (IOException e) {
            return Optional.empty();
        }
        for (var info : others) {
            try {
                var res = NodeCall.exchange(info.node(), info.endpoint(), Wire.request("vaultKey", Map.of("node", self)),
                        Duration.ofSeconds(20), onWaiting);
                if (res.path("ok").asBoolean(false)) return Optional.of(res.get("result"));
            } catch (RuntimeException ignored) {
            }
        }
        return Optional.empty();
    }

    private DelegatedUnlock() {}
}
