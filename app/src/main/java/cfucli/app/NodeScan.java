package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.NodeClient;
import cfucli.node.NodeInfo;
import cfucli.relay.Home;

/** What is running on this machine, found by reading the port files the nodes already write.
 *  <p>
 *  The tray therefore holds nothing. It can be killed and started again at any moment without
 *  touching a live session, and a node works perfectly well with no tray at all - which is what
 *  keeps the headless and agent paths honest. */
public final class NodeScan {

    public static List<NodeCard> scan() {
        var out = new ArrayList<NodeCard>();
        try (var files = Files.list(Home.subdir("run"))) {
            for (var f : files.sorted().toList()) {
                var name = f.getFileName().toString();
                if (!name.startsWith("node-") || !name.endsWith(".json")) continue;
                var node = name.substring("node-".length(), name.length() - ".json".length());
                NodeInfo.read(node).filter(NodeInfo::processAlive).map(NodeScan::describe).ifPresent(out::addAll);
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    static List<NodeCard> describe(NodeInfo info) {
        var card = new NodeCard().node(info.node()).port(info.port()).pid(info.pid());
        try {
            var status = new NodeClient(info.node()).call("status", Map.of(), Duration.ofSeconds(4));
            return rows(info, status);
        } catch (RuntimeException e) {
            return List.of(card.role("unreachable").detail("running but not answering - " + Dialogs.reason(e)));
        }
    }

    /** One row per live session of the node (a node holds several since 0.9.2); a node with none is one idle row, and a node
     *  that does not list its sessions (an older one) is one row from its host and viewer fields. */
    static List<NodeCard> rows(NodeInfo info, JsonNode status) {
        var sessions = status.path("sessions");
        if (!sessions.isArray() || sessions.isEmpty())
            return List.of(fill(new NodeCard().node(info.node()).port(info.port()).pid(info.pid()), status));
        var out = new ArrayList<NodeCard>();
        for (var s : sessions) {
            var one = (com.fasterxml.jackson.databind.node.ObjectNode) status.deepCopy();
            var host = "host".equals(s.path("role").asText());
            one.set("host", host ? s : one.nullNode());
            one.set("viewer", host ? one.nullNode() : s);
            var card = fill(new NodeCard().node(info.node()).port(info.port()).pid(info.pid()), one);
            out.add(card.conn(info.node() + "#" + s.path("sessionId").asText()));
        }
        return out;
    }

    static NodeCard fill(NodeCard card, JsonNode status) {
        card.hasWindow(status.path("hasWindow").asBoolean(false))
                .windowVisible(status.path("windowVisible").asBoolean(false))
                .transport(status.path("transport").asText("unopened"))
                .recording(status.path("video").path("recording").asBoolean(false));
        var host = status.get("host");
        var viewer = status.get("viewer");
        if (host != null && !host.isNull()) {
            return card.role("host")
                    .sessionId(host.path("sessionId").asText())
                    .prettyId(host.path("prettyId").asText())
                    .connected(host.path("connected").asBoolean(false))
                    .locked(host.path("locked").asBoolean(false))
                    .viewOnly(host.path("viewOnly").asBoolean(false))
                    .shell(host.path("shell").asText(null))
                    .detail("sharing " + host.path("shell").asText("a shell") + "  ·  "
                            + (host.path("connected").asBoolean(false) ? "a viewer is connected" : "nobody connected yet")
                            + "  ·  " + host.path("columns").asInt(0) + "x" + host.path("rows").asInt(0));
        }
        if (viewer != null && !viewer.isNull()) {
            return card.role("viewer")
                    .sessionId(viewer.path("sessionId").asText())
                    .prettyId(cfucli.relay.Ids.prettySessionId(viewer.path("sessionId").asText()))
                    .connected(viewer.path("usable").asBoolean(false))
                    .locked(viewer.path("locked").asBoolean(false))
                    .viewOnly(viewer.path("viewOnly").asBoolean(false))
                    .shell(viewer.path("shell").asText(null))
                    .pathAnswering(viewer.path("pathAnswering").asBoolean(true) && !"HOST_SILENT".equals(viewer.path("state").asText()))
                    .quietSeconds(viewer.path("quietSeconds").asLong(0))
                    .farRecording(viewer.path("farRecording").asText(null))
                    .admission(admitting(viewer))
                    .detail("watching " + viewer.path("hostName").asText("a host") + "  ·  "
                            + viewer.path("detail").asText(""));
        }
        return card.role("idle").detail("no session - ready for host or join");
    }

    /** The words for a viewer the host has not let in (yet), from the node's status; null once it is in (D14). */
    static String admitting(JsonNode viewer) {
        var state = viewer.path("state").asText("");
        return state.equals("WAITING_FOR_HOST") || state.equals("NOT_LET_IN") ? viewer.path("detail").asText(null) : null;
    }

    public static String title(NodeCard c) {
        var id = c.prettyId() == null || c.prettyId().isBlank() ? "" : "  ·  " + c.prettyId();
        return c.node() + id;
    }

    public static String pill(NodeCard c) {
        // the far side recording its own screen shows here too, so the REC mark is on both sides (audit M5)
        return (Boolean.TRUE.equals(c.recording()) ? "● REC · " : c.farRecording() != null ? "● REC there · " : "") + state(c);
    }

    static String state(NodeCard c) {
        if (Boolean.TRUE.equals(c.locked())) return "locked";
        if (Boolean.TRUE.equals(c.viewOnly())) return "view only";
        return switch (c.role() == null ? "idle" : c.role()) {
            case "host" -> Boolean.TRUE.equals(c.connected()) ? "live" : "waiting";
            case "viewer" -> c.admission() != null ? c.admission() : Boolean.TRUE.equals(c.connected()) ? "connected" : "host silent";
            case "unreachable" -> "not answering";
            default -> "idle";
        };
    }

    public static String pillStyle(NodeCard c) {
        if (Boolean.TRUE.equals(c.locked())) return "pill-locked";
        if (Boolean.TRUE.equals(c.viewOnly())) return "pill-view";
        if ("unreachable".equals(c.role())) return "pill-locked";
        return Boolean.TRUE.equals(c.connected()) ? "pill-live" : "pill-wait";
    }

    private NodeScan() {}
}
