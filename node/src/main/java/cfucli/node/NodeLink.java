package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** What a caller does with a node: one verb, answered. A cli talks to a node over its pipe (NodeClient); the app's
 *  own window talks to the node inside its process directly (cfucli.app.InProcessNode). */
public interface NodeLink {

    JsonNode call(String verb, Map<String, Object> args, Duration timeout);

    default JsonNode call(String verb, Map<String, Object> args) {
        return call(verb, args, Duration.ofMinutes(10));
    }
}
