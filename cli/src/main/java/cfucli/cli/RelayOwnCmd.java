package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** Bring your own relay: one setting, the address of your own copy of the Worker with its key. Guide: docs/own-relay.md. */
@Command(name = "own", description = "Use your own relay on your own Cloudflare account (free plan), for your own full quota.",
        footer = {"", "Set it up once (about ten minutes, needs Node.js and a free Cloudflare account):",
                "  1. git clone https://github.com/cfucli/cfucli-worker && cd cfucli-worker && npm install",
                "  2. npx wrangler login",
                "  3. npx wrangler secret put RELAY_KEY        (type a long random key, 16+ characters)",
                "  4. npx wrangler deploy                      (prints https://cfucli-relay.<you>.workers.dev)",
                "  5. cfucli relay own \"https://cfucli-relay.<you>.workers.dev/?key=<the key>\"",
                "Both ends of a connection should use the same relay. Undo with: cfucli relay own --clear",
                "Full guide: https://github.com/cfucli/cfucli/blob/main/docs/own-relay.md"})
final class RelayOwnCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "https://<your worker>/?key=<RELAY_KEY>")
    String url;

    @Option(names = "--clear", description = "stop using your own relay")
    boolean clear;

    @Override
    public Integer call() {
        if (clear) {
            SettingsStore.update(s -> s.ownRelay(null));
            Out.line("ownRelay removed from " + SettingsStore.path() + "; the cfucli relay is used again.");
            return 0;
        }
        if (url == null) {
            var s = SettingsStore.load();
            Out.line(OwnRelay.configured()
                    ? "ownRelay = " + OwnRelay.wsUrl(s).map(u -> u.getHost()).orElse("?") + " (key hidden)"
                    : "No own relay set; the cfucli relay is used. See: cfucli relay own --help");
            return 0;
        }
        var no = OwnRelay.refusal(url);
        if (no != null) {
            Out.err("cfucli: that is not an own-relay address: " + no);
            return Exits.USAGE;
        }
        SettingsStore.update(s -> s.ownRelay(url.trim()));
        Out.line("ownRelay set in " + SettingsStore.path() + ". A running node picks it up when restarted: cfucli node stop");
        return 0;
    }
}
