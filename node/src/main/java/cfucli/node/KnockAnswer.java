package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.LocalWire;

/** The sealed answer to a knock, from both ends (audit M4).
 *  <p>
 *  A visitor that says {@code "v": 2} in its knock gets a keyed session: the answer carries 256 random bits of
 *  pairing and the host's session key, both sealed under the two pinned machine keys, and no password; the relay
 *  never holds anything it could guess offline, and cannot put a host key of its own in the meta. A visitor that
 *  says nothing (cfucli 0.8.6) gets the one-time password, sealed as before, and joins as before. */
final class KnockAnswer {

    static final int VERSION = 2;

    private KnockAnswer() {}

    /** What a visitor knocks with. */
    static ObjectNode knock(String node) {
        return LocalWire.obj().put("node", node).put("v", VERSION);
    }

    /** With the moment this visitor stops waiting, so the door never shows the knock after that (D13). */
    static ObjectNode knock(String node, Duration wait) {
        return knock(node).put("until", Instant.now().plus(wait).toEpochMilli());
    }

    static boolean keyedVisitor(JsonNode payload) {
        return payload.path("v").asInt(1) >= VERSION;
    }

    /** The host's yes, from the session {@link NodeService#startHost} just started. */
    static ObjectNode accepted(JsonNode started) {
        var r = LocalWire.obj().put("accepted", true).put("sessionId", started.path("sessionId").asText());
        if (started.hasNonNull("pairing")) r.put("pairing", started.path("pairing").asText()).put("hostKey", started.path("hostKey").asText());
        else r.put("password", started.path("password").asText());
        return r;
    }

    /** The join verb's arguments from an accepted answer: the pairing when the host sent one, else an older host's password. */
    static ObjectNode joinArgs(JsonNode answer) {
        var j = Wire.obj().put("sessionId", answer.path("sessionId").asText());
        if (answer.hasNonNull("pairing")) j.put("pairing", answer.path("pairing").asText()).put("hostKey", answer.path("hostKey").asText());
        else j.put("password", answer.path("password").asText());
        return j;
    }

    /** What a cli may see of a session started for a knock: never what opens it. */
    static ObjectNode shown(JsonNode started) {
        var s = started.deepCopy();
        if (s instanceof ObjectNode o) {
            o.remove(List.of("pairing", "hostKey", "password", "prettyPassword"));
            return o;
        }
        return Wire.obj();
    }
}
