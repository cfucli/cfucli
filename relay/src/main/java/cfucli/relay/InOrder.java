package cfucli.relay;

import module java.base;

/** Hands frames on strictly in sequence. An older or repeated seq is dropped; a newer one means
 *  frames are missing, so it is held while the gap is chased: after {@link #WAIT} the relay is read
 *  again from the last good record, then the sender is asked to resend, every {@link #ASK_EVERY},
 *  and after {@link #GIVE_UP} the loss is reported and delivery goes on. The first frame seen sets
 *  the start, because a link may join a stream midway. Used by the reader thread alone. */
final class InOrder {

    static final Duration WAIT = Duration.ofSeconds(2), ASK_EVERY = Duration.ofSeconds(5), GIVE_UP = Duration.ofSeconds(60);

    sealed interface Act permits None, Reread, Ask, GiveUp {}
    record None() implements Act {}
    record Reread(String fromId) implements Act {}
    record Ask(long from, long to) implements Act {}
    record GiveUp(long from, long to) implements Act {}

    final TreeMap<Long, Frame> held = new TreeMap<>();
    final AtomicLong dropped = new AtomicLong(), recovered = new AtomicLong(), lost = new AtomicLong();
    long expected = -1, gapSince, lastAsk;
    boolean reread;
    String lastGoodId;

    /** The frames now deliverable, in order. */
    List<Frame> accept(Frame f, String recordId) {
        if (expected < 0) expected = f.seq();
        if (f.seq() < expected || held.containsKey(f.seq())) {
            dropped.incrementAndGet();
            return List.of();
        }
        if (f.seq() > expected) {
            if (held.isEmpty()) {
                gapSince = System.nanoTime();
                reread = false;
                lastAsk = 0;
            }
            held.put(f.seq(), f);
            return List.of();
        }
        if (!held.isEmpty()) recovered.incrementAndGet();
        lastGoodId = recordId;
        var out = new ArrayList<Frame>();
        out.add(f);
        expected++;
        drain(out);
        return out;
    }

    void drain(List<Frame> out) {
        while (!held.isEmpty() && held.firstKey() == expected) {
            out.add(held.pollFirstEntry().getValue());
            expected++;
        }
    }

    boolean gapOpen() {
        return !held.isEmpty();
    }

    Act tick() {
        if (held.isEmpty()) return new None();
        var now = System.nanoTime();
        var age = now - gapSince;
        var to = held.firstKey() - 1;
        if (age > GIVE_UP.toNanos()) return new GiveUp(expected, to);
        if (age < WAIT.toNanos()) return new None();
        if (!reread) {
            reread = true;
            return new Reread(lastGoodId == null ? RelayTransport.FIRST_ID : lastGoodId);
        }
        if (now - lastAsk < ASK_EVERY.toNanos()) return new None();
        lastAsk = now;
        return new Ask(expected, to);
    }

    /** After giving up: count the loss and deliver what was held. */
    List<Frame> skipGap() {
        lost.addAndGet(held.firstKey() - expected);
        expected = held.firstKey();
        var out = new ArrayList<Frame>();
        drain(out);
        return out;
    }
}
