package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** Today's relay use at the cfucli Worker: used, share, left, reset time, and why it is refused if it is. */
@Command(name = "usage", description = "Your relay use today: used, your share, and when the day resets.")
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
        if (RelayQuota.daily(u)) {
            Out.line("day        " + u.month() + " (UTC)");
            Out.line("used       " + RelayQuota.size(u.usedBytes()) + " of your " + RelayQuota.size(u.quotaBytes()) + " share"
                    + (u.over() ? " (over it, allowed while the relay has room)" : ""));
            Out.line("left       " + RelayQuota.size(u.leftBytes()) + " of your share");
            Out.line("the day    " + RelayQuota.size(u.poolUsedBytes()) + " of " + RelayQuota.size(u.poolBytes()) + " used by everyone, shared among " + u.users() + " people");
            Out.line("resets     " + RelayQuota.resetTime(u, ZoneId.systemDefault()) + " your time (00:00 UTC)");
            if (u.busy()) Out.line("today      busy: people over their share are asked to wait until the reset");
        } else {
            Out.line("month      " + u.month());
            Out.line("used       " + RelayQuota.size(u.usedBytes()) + " of " + RelayQuota.size(u.quotaBytes()));
            Out.line("left       " + RelayQuota.size(u.leftBytes()));
            Out.line("resets     " + RelayQuota.resetDay(u));
            if (u.busy()) Out.line("today      busy: people over their share of today are asked to wait until 00:00 UTC");
        }
        if (u.refused() != null) {
            Out.line("");
            Out.line(RelayQuota.refusedMessage(u));
        }
        return 0;
    }
}
