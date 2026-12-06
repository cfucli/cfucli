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

    /** A standard user's machine never opens a socket Windows would ask about: direct and hole-punched
     *  connections are switched off (the relay is used), unless a rule for this program already exists.
     *  Seen 2026-12-06 on a laptop whose user could not approve the prompt. Returns whether it did so. */
    public static boolean spareStandardUserThePrompt(cfucli.relay.Settings settings) {
        if (!standardUser()) return false;
        if (Boolean.FALSE.equals(settings.lanDirect()) && Boolean.FALSE.equals(settings.warren())) return false;
        if (!now().willAsk()) return false;
        settings.lanDirect(false);
        settings.warren(false);
        cfucli.relay.SettingsStore.update(x -> x.lanDirect(false).warren(false));
        System.err.println("[node] this user cannot approve the Windows firewall question: direct connections are off, the relay is used");
        return true;
    }

    private FirewallCheck() {}
}
