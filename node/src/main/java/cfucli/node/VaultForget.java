package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.*;

/** Starting again without the vault (PRP 0018). The vault file is moved aside, still locked, and the next unlock makes
 *  a new one; nothing else on the machine changes (user, 2026-12-09: "clear vault only ... minimal").
 *  <p>
 *  {@code forget} is for a passphrase nobody knows: no passphrase, the word RESET instead, and only while no cfucli
 *  process holds the vault open. One that does keeps the old contacts and key in memory and would go on knocking and
 *  answering with them. Locked nodes hold nothing of the vault: they keep running, sessions by one-time code included,
 *  and let nothing past their gate but the OPEN verbs until a new vault is made ({@link VaultState#GONE}).
 *  <p>
 *  Who may ask (audit M2): as a node verb it is FULL, so a local program cannot do it with the word alone. The person at
 *  an unlock screen does it from the window's own process ({@link #fromThisProcess}, F4 in the window), and a terminal
 *  only where a person types the word ({@code cfucli vault reset --forgot}). It moves a file this user could move
 *  anyway; what the gate stops is a program that may only run cfucli. */
public final class VaultForget {

    static final String CONFIRM = "RESET";

    static JsonNode op(NodeService s, JsonNode a) {
        return switch (Wire.str(a, "do", "")) {
            case "forget" -> forget(s, a);
            case "verify" -> s.unlocked(s.vault.op(a));
            case "reset" -> stopHolders(s.node, (ObjectNode) s.vault.op(a), Wire.str(a, "passphrase", null));
            default -> s.vault.op(a);
        };
    }

    static JsonNode forget(NodeService s, JsonNode a) {
        if (!CONFIRM.equalsIgnoreCase(Wire.str(a, "confirm", "").strip()))
            throw new IllegalArgumentException("to start again without the passphrase, confirm with the word " + CONFIRM);
        if (s.vault.open != null) throw new IllegalStateException("cfucli is unlocked right now, so the passphrase was typed since it started."
                + " With it, cfucli vault reset --yes starts again. If nobody knows it any more, restart the computer so cfucli"
                + " starts locked, then reset. Nothing was changed.");
        var out = moveAside(s.node);
        // unlocked in the moment between the look and the move: it must not keep the old vault either
        s.vault.drop();
        return stopHolders(s.node, out, null);
    }

    /** The same from a window or terminal process that asks no node to do it: the word was typed there by a person. */
    public static JsonNode fromThisProcess() {
        return stopHolders(null, moveAside(null), null);
    }

    static ObjectNode moveAside(String self) {
        if (!Vault.exists()) throw new IllegalStateException("there is no vault to reset: the next unlock creates one");
        var open = holders(self);
        if (!open.isEmpty()) throw new IllegalStateException("cfucli is unlocked right now in " + String.join(", ", open)
                + ", which still hold the old vault: close those cfucli windows (or restart the computer), then try again. Nothing was changed.");
        return Wire.obj().put("reset", true).put("movedTo", Vault.reset().toString());
    }

    /** A node that held the vault stays closed once its file is gone (audit C1), so the stop carries the passphrase that
     *  was just proved for the reset; it is checked there against the vault that node still holds. */
    static JsonNode stopHolders(String self, ObjectNode out, String passphrase) {
        var stopped = out.putArray("stoppedNodes");
        for (var n : holders(self)) {
            try {
                var req = Wire.request("shutdown", Map.of());
                if (passphrase != null) req.putObject("lease").put("passphrase", passphrase);
                var info = NodeInfo.read(n).orElseThrow();
                var res = NodeCall.exchange(info, req, Duration.ofSeconds(10), w -> {});
                if (!res.path("ok").asBoolean(false)) throw new IllegalStateException(res.path("error").asText());
                stopped.add(n);
            } catch (RuntimeException e) {
                out.withArray("notStopped").add(n);
            }
        }
        return out;
    }

    /** The running nodes of this home but {@code self} that have the vault open. One that does not answer cannot serve
     *  anyone either, so it is not counted. */
    static List<String> holders(String self) {
        try (var files = Files.list(Home.subdir("run"))) {
            return files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("node-") && n.endsWith(".json"))
                    .map(n -> n.substring(5, n.length() - 5)).filter(n -> !n.equals(self)).sorted()
                    .filter(n -> NodeInfo.read(n).filter(NodeInfo::processAlive).isPresent())
                    .filter(VaultForget::unlocked).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    static boolean unlocked(String node) {
        try {
            return new NodeClient(node).call("vault", Map.of("do", "status"), Duration.ofSeconds(5)).path("unlocked").asBoolean(false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private VaultForget() {}
}
