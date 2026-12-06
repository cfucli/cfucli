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

    /** True on Windows when this user is not an administrator (not even a filtered one): the firewall's
     *  "allow this app?" question then asks for administrator credentials, which such a person cannot
     *  give, and a Cancel leaves a block rule for good. */
    public static boolean standardUser() {
        if (!cfucli.relay.Platform.isWindows()) return false;
        try {
            var p = new ProcessBuilder("whoami", "/groups").redirectErrorStream(true).start();
            var out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            p.waitFor();
            return !out.contains("S-1-5-32-544");
        } catch (java.io.IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A standard user's machine does not open the one thing Windows asks about and only an administrator can
     *  allow: the LAN listener (a TCP port other computers connect to). Hole punching stays on: it starts from
     *  this side, the firewall lets the answers back in, and it reached the other end on a laptop whose user could
     *  not approve the question (2026-12-06, same network, "now connected over warren"). Unless a rule for this
     *  program already exists. Returns whether it changed anything. */
    public static boolean spareStandardUserThePrompt(cfucli.relay.Settings settings) {
        if (!standardUser()) return false;
        if (Boolean.FALSE.equals(settings.lanDirect())) return false;
        if (!now().willAsk()) return false;
        settings.lanDirect(false);
        cfucli.relay.SettingsStore.update(x -> x.lanDirect(false));
        System.err.println("[node] this user cannot approve the Windows firewall question: no LAN listener, hole punching and the relay stay");
        return true;
    }

    private FirewallCheck() {}
}
