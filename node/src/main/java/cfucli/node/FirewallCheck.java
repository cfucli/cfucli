package cfucli.node;

import module java.base;
import cfucli.warren.p2p.*;

/** The Windows firewall's answer for this program, asked once in the background (it takes about a
 *  second) and again whenever a caller says the network may have changed. Null until the first
 *  answer arrives. */
public final class FirewallCheck {

    static volatile FirewallFacts last;
    static final AtomicBoolean running = new AtomicBoolean();

    public static FirewallFacts last() {
        if (last == null) refresh();
        return last;
    }

    public static void refresh() {
        if (!running.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("firewall check").start(() -> {
            try {
                last = Firewall.check();
            } finally {
                running.set(false);
            }
        });
    }

    /** Blocking, for the one place that must know before it goes on: the question before hosting. */
    public static FirewallFacts now() {
        last = Firewall.check();
        return last;
    }

    private FirewallCheck() {}
}
