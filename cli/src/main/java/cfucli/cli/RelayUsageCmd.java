package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** This month's relay use at the cfucli Worker: used, quota, left, reset date, and why it is refused if it is. */
@Command(name = "usage", description = "Your relay use this month: used, left, and when it resets.")
final class RelayUsageCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;


    @Override
    public Integer call() throws Exception {
        if (OwnRelay.configured()) {
            Out.line("This machine relays through your own relay (cfucli relay own); its limits are your Cloudflare plan's.");
            return 0;
        }
        // The node asks with the sign-in it keeps in the vault.
        var st = opts.client().call("account", Map.of(), Duration.ofSeconds(10));
        if (!st.path("signedIn").asBoolean()) {
            Out.line(!st.path("unlocked").asBoolean() ? "cfucli is locked: run cfucli unlock first."
                    : "Not signed in. The cfucli relay serves signed-in people only (cfucli login);"
                      + " direct and hole-punched connections work without it.");
            return 0;
        }
        RelayUsage u;
        try {
            u = RelayQuota.from(opts.client().call("relayUsage", Map.of(), Duration.ofSeconds(30)));
        } catch (RuntimeException e) {
            Out.err("cfucli: " + e.getMessage());
            return Exits.FAILED;
        }
        if (opts.json) {
            Out.line(RelayQuota.json(u));
            return 0;
        }
        Out.line("month      " + u.month());
        Out.line("used       " + RelayQuota.size(u.usedBytes()) + " of " + RelayQuota.size(u.quotaBytes()));
        Out.line("left       " + RelayQuota.size(u.leftBytes()));
        Out.line("resets     " + RelayQuota.resetDay(u));
        if (u.busy()) Out.line("today      busy: people over their share of today are asked to wait until 00:00 UTC");
        if (u.refused() != null) {
            Out.line("");
            Out.line(RelayQuota.refusedMessage(u));
        }
        return 0;
    }
}
