package cfucli.relay;

import module java.base;

/** Appends one stream's frames exactly once through dropped connections. An append whose answer
 *  was lost may or may not have landed, so before trying again the tail after the last confirmed
 *  append is read back: only this end writes the stream, so its own bytes there mean it landed.
 *  Without this a lost answer either dropped the frame or, retried blindly, doubled it. */
final class SureAppend {

    static final Duration PATIENCE = Duration.ofSeconds(90), PAUSE = Duration.ofSeconds(1);
    static final int LOOK_BACK = 16;

    final RelayTransport transport;
    final String stream;
    final long maxLen;
    final AtomicLong retried = new AtomicLong();

    String lastId;

    SureAppend(RelayTransport transport, String stream, long maxLen) {
        this.transport = transport;
        this.stream = stream;
        this.maxLen = maxLen;
    }

    synchronized String append(byte[] wire) {
        var deadline = System.nanoTime() + PATIENCE.toNanos();
        var unsure = false;
        RuntimeException last = null;
        while (true) {
            try {
                var landed = unsure ? landed(wire) : null;
                lastId = landed != null ? landed : transport.append(stream, wire, maxLen);
                return lastId;
            } catch (RuntimeException e) {
                last = e;
                unsure = true;
                retried.incrementAndGet();
            }
            if (System.nanoTime() > deadline || !RelayLink.backOff(PAUSE)) {
                throw new IllegalStateException("relay unreachable for " + PATIENCE.toSeconds() + "s, frame not sent: "
                        + last.getMessage(), last);
            }
        }
    }

    /** The id our bytes landed under, or null if they did not. Throws while the relay is still unreachable. */
    String landed(byte[] wire) {
        var from = lastId == null ? RelayTransport.FIRST_ID : lastId;
        for (var r : transport.read(stream, from, LOOK_BACK, Duration.ZERO)) {
            if (Arrays.equals(r.payload(), wire)) return r.id();
        }
        return null;
    }
}
