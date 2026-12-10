package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** After join, connect or request: a host with a person at it asks them before letting this viewer in, so the session
 *  is first WAITING_FOR_HOST, not usable (D14). The cli says so and waits for the answer: in, NOT_LET_IN, or still
 *  waiting when the wait is over. */
final class Admission {

    /** A little longer than the host's question stays open (two minutes). */
    static final Duration WAIT = Duration.ofSeconds(150);

    /** The joined result, its status replaced by the one after the host answered (or the wait ran out). */
    static JsonNode await(CommonOpts opts, JsonNode joined) {
        if (!"WAITING_FOR_HOST".equals(joined.path("status").path("state").asText())) return joined;
        if (!opts.json) Out.err(joined.path("status").path("detail").asText("waiting for the host to let you in")
                + " (the person there is asked first)...");
        var deadline = Instant.now().plus(WAIT);
        var status = joined.path("status");
        while (Instant.now().isBefore(deadline) && "WAITING_FOR_HOST".equals(status.path("state").asText())) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            var viewer = opts.client().call("status", Map.of(), Duration.ofSeconds(20)).path("viewer");
            if (viewer.isMissingNode() || viewer.isNull()) break;
            status = viewer;
        }
        if (joined instanceof ObjectNode o) {
            var copy = o.deepCopy();
            copy.set("status", status);
            return copy;
        }
        return joined;
    }

    private Admission() {}
}
