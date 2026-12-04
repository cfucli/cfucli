package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.warren.wormhole.dilation.Subchannel;

/** A request path to the host's warren door: one subchannel, one message per request and per
 *  answer. A late answer would pair with the next request, so a timeout ends the subchannel. */
final class SubchannelConn implements WireConn {

    final Subchannel sc;

    SubchannelConn(Subchannel sc) {
        this.sc = sc;
    }

    @Override
    public JsonNode call(ObjectNode req, Duration timeout) {
        try {
            sc.write(LocalWire.line(req).getBytes(StandardCharsets.UTF_8));
            var answer = sc.read(timeout);
            if (answer == null) {
                throw new IllegalStateException(sc.isOpen() ? "warren: no answer in " + timeout.toSeconds() + "s"
                        : "warren: the host closed the subchannel");
            }
            var res = LocalWire.parse(new String(answer, StandardCharsets.UTF_8));
            if (!res.path("ok").asBoolean(false)) throw new IllegalStateException(res.path("error").asText("refused"));
            return res;
        } catch (IOException e) {
            throw new UncheckedIOException("warren call failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }

    @Override
    public boolean alive() {
        return sc.isOpen();
    }

    @Override
    public void close() {
        try {
            sc.close();
        } catch (IOException ignored) {
        }
    }
}
