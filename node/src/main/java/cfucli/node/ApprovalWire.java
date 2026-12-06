package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** An approval request as the node sends it to the window over the window's own connection, and
 *  back. Only what the kernel said goes over (pids, programs, start times): the window, on the same
 *  machine, walks the process tree itself to draw the chain, and the node checks the answer against
 *  its own view before granting anything. */
public final class ApprovalWire {

    static final CfuRules RULES = new CfuRules();

    public static ObjectNode attest(long id, Approval.Request<CfuScope> r) {
        var n = head("attest", id, r.client(), r.requested(), r.app());
        var chain = n.putArray("chain");
        r.chain().forEach(a -> chain.add(link(a.pid(), a.imagePath(), a.startInstant())));
        return n;
    }

    public static ObjectNode trust(long id, TrustApproval.Request<CfuScope> r) {
        var n = head("trust", id, r.client(), r.requested(), r.app());
        n.set("target", link(r.target().pid(), r.target().imagePath(), r.target().startInstant()));
        return n;
    }

    static ObjectNode head(String kind, long id, PeerIdentity client, CfuScope scope, String app) {
        var n = Wire.obj().put("ask", kind).put("id", id).put("app", app);
        n.set("client", link(client.pid(), client.imagePath(), client.startInstant()));
        RULES.writeScope(n.putObject("scope"), scope);
        return n;
    }

    static ObjectNode link(long pid, String image, Optional<Instant> start) {
        var n = Wire.obj().put("pid", pid).put("image", image);
        start.ifPresent(s -> n.put("start", s.toString()));
        return n;
    }

    public static String kind(JsonNode ask) {
        return ask.path("ask").asText();
    }

    public static long id(JsonNode ask) {
        return ask.path("id").asLong();
    }

    public static PeerIdentity client(JsonNode ask) {
        var raw = raw(ask.path("client"));
        return new PeerIdentity(raw.pid(), raw.imagePath(), raw.startInstant());
    }

    public static ProcessTree.RawLink raw(JsonNode n) {
        return new ProcessTree.RawLink(n.path("pid").asLong(), n.path("image").asText("(unknown)"),
                n.hasNonNull("start") ? Optional.of(Instant.parse(n.get("start").asText())) : Optional.empty());
    }

    public static List<ProcessTree.RawLink> chain(JsonNode ask) {
        var out = new ArrayList<ProcessTree.RawLink>();
        ask.path("chain").forEach(n -> out.add(raw(n)));
        return out;
    }

    public static CfuScope scope(JsonNode ask) {
        return RULES.readScope(ask.path("scope"));
    }

    public static String app(JsonNode ask) {
        return ask.path("app").asText("cfucli");
    }

    public static ObjectNode approved(long id, long anchorPid, int minutes) {
        return Wire.obj().put("id", id).put("ok", true).put("anchorPid", anchorPid).put("minutes", minutes);
    }

    public static ObjectNode refused(long id) {
        return Wire.obj().put("id", id).put("ok", false);
    }

    private ApprovalWire() {}
}
