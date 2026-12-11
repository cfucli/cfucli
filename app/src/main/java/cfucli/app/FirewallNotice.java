package cfucli.app;

import module java.base;
import cfucli.node.FirewallCheck;

/** Said before the first listening socket, which is what makes Windows ask "allow this app?". That
 *  question comes once: a Cancel leaves a block rule nobody can undo without an administrator, and
 *  the person never learns what it cost. So they hear it here first, only when Windows is actually
 *  about to ask (no rule yet for this program on this network). */
final class FirewallNotice {

    /** True to go on, false when the person chose to stop here. */
    static boolean beforeListening() {
        // A person who cannot approve the question is not asked it: direct connections are switched off instead.
        if (FirewallCheck.spareStandardUserThePrompt(cfucli.relay.SettingsStore.load())) return true;
        var fw = FirewallCheck.now();
        if (!fw.willAsk()) return true;
        var publicNet = String.valueOf(fw.network()).contains("public");
        var answer = Dialogs.choose(null, "Windows is about to ask about cfucli",
                "Windows will now ask whether cfucli may accept connections on this " + fw.network() + " network.\n\n"
                + "Allow lets the other computer connect straight to this one: the fastest way, with no relay in between.\n\n"
                + "If you choose Cancel, cfucli still works. It reaches the other end by hole punching or through the "
                + "relay, which can be slower and counts against the relay's monthly allowance. The bar under the "
                + "terminal shows which ways work. Changing the answer later needs an administrator."
                + (publicNet ? "\n\nThis network is marked Public, so Allow covers public networks only." : ""),
                List.of("F2  Continue", "Esc  Not now"), Icons.HOST_ACCENT);
        return answer == 0;
    }

    private FirewallNotice() {}
}
