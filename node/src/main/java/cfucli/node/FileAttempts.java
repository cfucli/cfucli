package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import static cfucli.node.FileWire.*;

/** The sender's side of a route that can fail and fall through: wormhole and Drive. The receiver
 *  answers every attempt with a FILE_DONE carrying its attempt number - ok, or fallback with the
 *  reason - and the sender waits here for that answer. A late answer for an older attempt is
 *  dropped, so it cannot decide the attempt after it. */
final class FileAttempts {

    final Map<String, CompletableFuture<JsonNode>> open = new ConcurrentHashMap<>();
    final Map<String, Integer> numbers = new ConcurrentHashMap<>();

    /** @return the number the offer must carry */
    int start(String xferId, CompletableFuture<JsonNode> answer) {
        var n = numbers.merge(xferId, 1, Integer::sum);
        open.put(xferId + "#" + n, answer);
        return n;
    }

    /** @return true when the frame was the answer to an attempt this end is waiting on */
    boolean answer(JsonNode payload) {
        var key = Wire.str(payload, XFER, "") + "#" + Wire.l(payload, ATTEMPT, 0);
        var f = open.remove(key);
        if (f != null) f.complete(payload.deepCopy());
        return f != null;
    }

    void forget(String xferId) {
        numbers.remove(xferId);
        open.keySet().removeIf(k -> k.startsWith(xferId + "#"));
    }

    void closeAll() {
        open.values().forEach(f -> f.cancel(true));
        open.clear();
        numbers.clear();
    }
}
