package cfucli.relay;

import module java.base;

import static cfucli.relay.RelayRoundTrip.say;

/** What one end of {@link LinkDropProbe} sent and received. */
final class Tally {

    final String name;
    final List<Long> received = new CopyOnWriteArrayList<>();
    final AtomicLong sent = new AtomicLong(), sendErrors = new AtomicLong(), errors = new AtomicLong();
    volatile String lastError;

    Tally(String name) {
        this.name = name;
    }

    void got(Frame f) {
        received.add(Long.parseLong(new String(f.payload(), StandardCharsets.UTF_8)));
    }

    void error(Throwable e) {
        errors.incrementAndGet();
        lastError = e.getMessage();
    }

    boolean report(long expected) {
        var seen = new HashSet<Long>();
        var dups = 0L;
        var disorder = 0L;
        var prev = -1L;
        for (var n : received) {
            if (!seen.add(n)) dups++;
            if (n < prev) disorder++;
            prev = n;
        }
        var lost = 0L;
        for (var i = 0L; i < expected; i++) if (!seen.contains(i)) lost++;
        say(name + ": received " + received.size() + " of " + expected + " sent by the other end; lost " + lost
                + ", duplicated " + dups + ", out of order " + disorder + "; own send errors " + sendErrors.get()
                + ", errors " + errors.get() + (lastError == null ? "" : " (last: " + lastError + ")"));
        return lost == 0 && dups == 0 && disorder == 0;
    }
}
