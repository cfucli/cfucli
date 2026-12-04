package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** The month's relay usage line (000M), fetched in the background and at most every few minutes:
 *  each fetch is a request to the Worker, and the number moves slowly. Null when not signed in,
 *  on the user's own relay, or before the first answer. */
public final class RelayUsageCheck {

    static final Duration EVERY = Duration.ofMinutes(5);
    static volatile String line;
    static volatile long fetchedAt;
    static final AtomicBoolean running = new AtomicBoolean();

    public static String line() {
        if (System.currentTimeMillis() - fetchedAt > EVERY.toMillis()) refresh();
        return line;
    }

    public static void refresh() {
        if (!running.compareAndSet(false, true)) return;
        fetchedAt = System.currentTimeMillis();
        Thread.ofVirtual().name("relay usage").start(() -> {
            try {
                line = RelayQuota.fetch().map(RelayQuota::statusLine).orElse(null);
            } catch (Exception e) {
                line = null;
            } finally {
                running.set(false);
            }
        });
    }

    private RelayUsageCheck() {}
}
