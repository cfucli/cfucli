package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.NodeLink;

/** A node link that names one session of its node on every call, so a window tab talks to its own session when the node
 *  holds several (PRP 001C phase 3b). */
final class SessionLink implements NodeLink {

    final NodeLink inner;
    final String session;

    SessionLink(NodeLink inner, String session) {
        this.inner = inner;
        this.session = session;
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        var a = new LinkedHashMap<String, Object>(args == null ? Map.of() : args);
        a.putIfAbsent("session", session);
        return inner.call(verb, a, timeout);
    }
}
