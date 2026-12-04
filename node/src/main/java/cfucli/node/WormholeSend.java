package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.FrameType;
import cfucli.warren.wormhole.Stage;
import static cfucli.node.FileWire.*;

/** Sending a file by magic-wormhole. The code goes to the far end inside this session's own
 *  encrypted channel, so nobody reads it out; the far end opens the wormhole and receives.
 *  <p>
 *  Returns once the far end says the file is in place. Throws why not: the far end never opened the
 *  wormhole (an older cfucli there), the servers were unreachable, or the transfer broke. */
final class WormholeSend {

    static final Duration PEER_WAIT = Duration.ofSeconds(60);

    static void run(FileMover mover, String xferId, Path source, ObjectNode offer, long waitMs, AtomicBoolean moved) {
        var answer = new CompletableFuture<JsonNode>();
        var attempt = mover.attempts.start(xferId, answer);
        var met = new CompletableFuture<Void>();
        var t = start(mover, source, met, moved);
        var ok = false;
        try {
            t.future().whenComplete((r, e) -> { if (e != null) answer.completeExceptionally(e); });
            var o = offer.deepCopy().put(ROUTE, FileRoute.WORMHOLE).put(CODE, t.code()).put(ATTEMPT, attempt);
            mover.end.send(FrameType.FILE_OFFER, bytes(o));
            await(CompletableFuture.anyOf(met, answer), PEER_WAIT.toMillis(),
                    "the far end did not open the wormhole within " + PEER_WAIT.toSeconds() + "s (an older cfucli there?)");
            var a = (JsonNode) await(answer, waitMs, "the wormhole transfer did not finish within " + waitMs / 1000 + "s");
            if (!Wire.bool(a, OK, false)) throw new IllegalStateException(Wire.str(a, ERROR, "the far end gave no reason"));
            ok = true;
        } finally {
            if (!ok) t.cancel();
        }
    }

    static cfucli.warren.wormhole.Transfer start(FileMover mover, Path source, CompletableFuture<Void> met, AtomicBoolean moved) {
        try {
            return WormholeSetup.wormhole(mover.end.settings()).send(source, p -> {
                if (p.stage() != Stage.WAITING_FOR_PEER) met.complete(null);
                if (p.stage() == Stage.TRANSFERRING) moved.set(true);
            });
        } catch (Exception e) {
            throw new IllegalStateException("could not open a wormhole: " + WormholeSetup.why(e), e);
        }
    }

    static Object await(CompletableFuture<?> f, long millis, String timeout) {
        try {
            return f.get(millis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException(timeout);
        } catch (ExecutionException e) {
            throw new IllegalStateException(WormholeSetup.why(e), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }

    private WormholeSend() {}
}
