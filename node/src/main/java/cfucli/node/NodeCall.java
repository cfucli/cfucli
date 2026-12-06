package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import leasegate.transport.FrameIo;
import leasegate.transport.LeaseDeniedException;

/** One request and its answer over the node's endpoint. A pipe read has no timeout of its own, so
 *  a watchdog wakes it at the deadline; a "waiting" frame (a human is being asked in the window)
 *  moves the deadline out to APPROVAL_WAIT, so a short call does not give up on the human. */
final class NodeCall {

    static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r, "node-call-watchdog");
        t.setDaemon(true);
        return t;
    });

    static JsonNode exchange(NodeInfo info, JsonNode req, Duration timeout, Consumer<String> onWaiting) {
        var node = info.node();
        FrameIo io;
        try {
            io = NodeEndpoint.connect(info);
        } catch (LeaseDeniedException e) {
            throw new IllegalStateException("cannot reach node '" + node + "': " + e.getMessage(), e);
        }
        var timedOut = new AtomicBoolean();
        var dog = new AtomicReference<ScheduledFuture<?>>(arm(io, timeout, timedOut));
        try (io) {
            io.writeFrame(Wire.line(req));
            while (true) {
                var line = io.readFrame();
                if (line == null) {
                    if (timedOut.get()) throw new IllegalStateException("node '" + node + "' did not answer '"
                            + req.path("verb").asText() + "' in time");
                    throw new IllegalStateException("node '" + node + "' closed the connection without answering");
                }
                var res = Wire.parse(line);
                if (!res.has("waiting")) return res;
                onWaiting.accept(res.get("waiting").asText());
                dog.getAndSet(arm(io, timeout.compareTo(NodeClient.APPROVAL_WAIT) > 0 ? timeout : NodeClient.APPROVAL_WAIT, timedOut))
                        .cancel(false);
            }
        } finally {
            dog.get().cancel(false);
        }
    }

    static ScheduledFuture<?> arm(FrameIo io, Duration after, AtomicBoolean timedOut) {
        return WATCHDOG.schedule(() -> {
            timedOut.set(true);
            io.cancelPendingIo();
        }, Math.max(1, after.toMillis()), TimeUnit.MILLISECONDS);
    }

    private NodeCall() {}
}
