package cfucli.node;

import cfucli.relay.Settings;
import cfucli.wormhole.*;

/** The magic-wormhole configuration both halves use: the public servers unless settings name others
 *  ({@code wormholeMailboxUrl}, {@code wormholeTransitRelay}; "off" as the mailbox switches the route off).
 *  The app id is cfucli's own, so a code from a cfucli transfer cannot be claimed by an official client
 *  that happens to type it, and only two cfucli ends meet, which also makes the transfer dilated. */
final class WormholeSetup {

    static final String APP_ID = "cfucli.github.io/file-route";

    static boolean enabled(Settings s) {
        var m = s == null ? null : s.wormholeMailboxUrl();
        return m == null || !"off".equalsIgnoreCase(m.trim());
    }

    static Wormhole wormhole(Settings s) {
        var c = new WormholeConfig().appId(APP_ID);
        if (s != null && s.wormholeMailboxUrl() != null && !s.wormholeMailboxUrl().isBlank()) c.mailboxUrl(s.wormholeMailboxUrl().trim());
        if (s != null && s.wormholeTransitRelay() != null && !s.wormholeTransitRelay().isBlank()) c.transitRelay(s.wormholeTransitRelay().trim());
        return new Wormhole(c);
    }

    static String why(Throwable e) {
        var c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
        return c.getMessage() == null ? c.toString() : c.getMessage();
    }

    private WormholeSetup() {}
}
