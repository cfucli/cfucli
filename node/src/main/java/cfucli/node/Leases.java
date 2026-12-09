package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import leasegate.core.LeaseEngine;

/** What this node has let in, for {@code cfucli leases} and the window's list: each lease with
 *  its anchor and end, the leases other nodes of this home gave (which count here too), and each
 *  window trusted for its life. */
final class Leases {

    static JsonNode list(LeaseEngine<CfuScope> engine, TrustedWindows windows, boolean approver, List<Map.Entry<String, JsonNode>> shared) {
        var n = Wire.obj().put("approver", approver);
        var ls = n.putArray("leases");
        for (var g : engine.activeGrants()) {
            ls.addObject().put("id", g.id()).put("tier", g.scope().tier().name())
                    .put("detail", Objects.toString(g.scope().detail(), ""))
                    .put("client", g.anyClient() ? "any program under the anchor" : g.clientImagePath())
                    .put("anchorPid", g.anchorPid()).put("anchor", g.anchorImagePath())
                    .put("minutes", g.durationMinutes()).put("expiresAt", g.expiresAt().toString());
        }
        for (var e : shared) {
            var g = e.getValue();
            ls.addObject().put("id", g.path("id").asText()).put("tier", g.path("tier").asText())
                    .put("detail", g.path("detail").asText(""))
                    .put("client", g.path("client").isNull() ? "any program under the anchor" : g.path("client").asText())
                    .put("anchorPid", g.path("anchorPid").asLong()).put("anchor", g.path("anchor").asText(""))
                    .put("expiresAt", g.path("expiresAt").asText()).put("node", e.getKey());
        }
        var ws = n.putArray("windows");
        for (var w : windows.live())
            ws.addObject().put("pid", w.pid()).put("image", w.image()).put("commandLine", w.commandLine());
        return n;
    }

    private Leases() {}
}
