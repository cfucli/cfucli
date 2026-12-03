package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** The presence verbs for a signed-in machine, answered by the rendezvous directory instead of the
 *  Upstash roster. The answers keep the shapes the cli already prints; the identity shown is the
 *  person's email, and no machine is ever named to the other side. */
final class DirectoryVerbs {

    final NodeService svc;
    final DirectoryLink link;

    DirectoryVerbs(NodeService svc, DirectoryLink link) {
        this.svc = svc;
        this.link = link;
    }

    JsonNode available(JsonNode a) {
        var on = Wire.bool(a, "value", true);
        svc.settings.presenceAvailable(on);
        SettingsStore.update(s -> s.presenceAvailable(on));
        if (on) link.directory();
        else link.tick();
        return Wire.obj().put("available", on).put("identityName", link.account().email());
    }

    JsonNode online() {
        var people = link.directory().call("online").path("people");
        return Json.array(StreamSupport.stream(people.spliterator(), false).map(p -> Wire.obj()
                .put("identity", p.path("email").asText())
                .put("online", p.path("online").asBoolean())
                .put("groups", String.join(", ", StreamSupport.stream(p.path("groups").spliterator(), false).map(JsonNode::asText).toList()))
        ).toList());
    }

    JsonNode request(JsonNode a) {
        var to = Wire.str(a, "identity", "").trim();
        if (to.isBlank()) throw new IllegalArgumentException("request needs the email of the person to ask - see 'online'");
        var wait = Duration.ofMillis(Wire.l(a, "waitMs", Duration.ofSeconds(60).toMillis()));
        var sent = link.directory().call("request", Wire.obj().put("to", to));
        var reply = link.awaitReply(sent.path("requestId").asText(), wait);
        if (reply == null) throw new IllegalStateException(to + " did not answer within " + wait.toSeconds() + "s");
        if (!reply.path("accepted").asBoolean()) throw new IllegalStateException(to + " declined"
                + (reply.hasNonNull("reason") ? ": " + reply.path("reason").asText() : ""));
        return svc.join(Wire.obj().put("sessionId", reply.path("sessionId").asText()).put("password", reply.path("password").asText()));
    }

    JsonNode requests() {
        var list = link.directory().call("requests").path("requests");
        return Json.array(StreamSupport.stream(list.spliterator(), false).map(r -> Wire.obj()
                .put("requesterIdentity", r.path("from").asText())
                .put("requestId", r.path("requestId").asText())
                .put("fromNode", "")
                .put("secondsAgo", (System.currentTimeMillis() - r.path("at").asLong()) / 1000)
        ).toList());
    }

    /** Starts hosting first, so the answer can carry the session; if another of this person's
     *  machines answered in the meantime, the session just started is ended again. */
    JsonNode approve(JsonNode a) {
        var from = pendingFrom(a);
        var hostArgs = Wire.obj();
        var shell = Wire.str(a, "shell", null);
        if (shell != null) hostArgs.put("shell", shell);
        var cwd = Wire.str(a, "cwd", null);
        if (cwd != null) hostArgs.put("cwd", cwd);
        var started = svc.startHost(hostArgs);
        try {
            link.directory().call("answer", Wire.obj().put("requestId", Wire.str(a, "requestId", "")).put("accept", true)
                    .put("sessionId", started.path("sessionId").asText()).put("password", started.path("password").asText()));
        } catch (RuntimeException e) {
            svc.end();
            throw e;
        }
        return Wire.obj().put("approved", true).put("requesterIdentity", from).set("session", started);
    }

    JsonNode decline(JsonNode a) {
        var from = pendingFrom(a);
        var args = Wire.obj().put("requestId", Wire.str(a, "requestId", "")).put("accept", false);
        var reason = Wire.str(a, "reason", null);
        if (reason != null) args.put("reason", reason);
        link.directory().call("answer", args);
        return Wire.obj().put("declined", true).put("requesterIdentity", from);
    }

    String pendingFrom(JsonNode a) {
        var id = Wire.str(a, "requestId", "");
        if (id.isBlank()) throw new IllegalArgumentException("needs the request id - see 'requests'");
        for (var r : requests()) if (r.path("requestId").asText().equals(id)) return r.path("requesterIdentity").asText();
        throw new NoSuchElementException("no pending request " + id + " - it was answered on another machine, withdrawn,"
                + " or it expired; see 'requests'");
    }

    /** Group and account operations, passed through as the contract names them. */
    JsonNode dir(JsonNode a) {
        var op = Wire.str(a, "op", "");
        var args = a instanceof com.fasterxml.jackson.databind.node.ObjectNode o ? o.deepCopy() : Wire.obj();
        args.remove("op");
        var res = link.directory().call(op, args);
        if ("signOut".equals(op) || "deleteAccount".equals(op)) {
            AccountStore.delete();
            link.account();
        }
        return res;
    }
}
