package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Home;

/** The asking side of VaultHandover: every other node of this home that is running, in turn, is asked to hand over its
 *  open vault. Only a window a trusted window started itself gets it, by the one-time secret that window put in its
 *  environment ({@link #ENV}). Empty when none would (all locked, no secret, a used one): the caller then asks the
 *  passphrase as before. */
public final class DelegatedUnlock {

    /** Where a window started by a trusted window finds its one-time secret. */
    public static final String ENV = "CFUCLI_HANDOVER";

    public static Optional<JsonNode> ask(String self, Consumer<String> onWaiting) {
        List<NodeInfo> others;
        try (var files = Files.list(Home.subdir("run"))) {
            others = files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("node-") && n.endsWith(".json"))
                    .map(n -> n.substring(5, n.length() - 5)).filter(n -> !n.equals(self))
                    .flatMap(n -> NodeInfo.read(n).stream()).filter(i -> i.processAlive() && !i.older()).toList();
        } catch (IOException e) {
            return Optional.empty();
        }
        var args = new HashMap<String, Object>(Map.of("node", self));
        var secret = System.getenv(ENV);
        if (secret != null && !secret.isBlank()) args.put("spawnSecret", secret);
        for (var info : others) {
            try {
                var res = NodeCall.exchange(info, Wire.request("vaultKey", args), Duration.ofSeconds(20), onWaiting);
                if (res.path("ok").asBoolean(false)) return Optional.of(res.get("result"));
            } catch (RuntimeException ignored) {
            }
        }
        return Optional.empty();
    }

    /** A one-time secret from {@code node} (this process must be a window it trusts) for a window about to be started;
     *  null when it will not give one, and the new window then asks the passphrase. */
    public static String secretFor(String node) {
        try {
            var info = NodeInfo.read(node).filter(NodeInfo::processAlive).orElse(null);
            if (info == null) return null;
            var res = NodeCall.exchange(info, Wire.request("handoverSecret", Map.of()), Duration.ofSeconds(3), w -> {});
            return res.path("ok").asBoolean(false) ? res.path("result").path("secret").asText(null) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private DelegatedUnlock() {}
}
