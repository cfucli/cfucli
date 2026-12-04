package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** Which relays a connection may fall back to after direct and hole-punched paths. */
@Command(name = "policy", description = "Show or set which relays may be used: auto (default), none, own, public.")
final class RelayPolicyCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "auto | none | own | public")
    String value;

    @Override
    public Integer call() {
        if (value == null) {
            var p = RelayPolicy.of(SettingsStore.load());
            Out.line("relayPolicy = " + p.name().toLowerCase(Locale.ROOT) + ": " + p.explain());
            return 0;
        }
        RelayPolicy p;
        try {
            p = RelayPolicy.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            Out.err("cfucli: relay policy is one of auto, none, own, public");
            return Exits.USAGE;
        }
        if (p == RelayPolicy.OWN && !OwnRelay.configured()) Out.line("note: no own relay is set yet (cfucli relay own --help)");
        SettingsStore.update(s -> s.relayPolicy(p.name()));
        Out.line("relayPolicy = " + p.name().toLowerCase(Locale.ROOT) + ": " + p.explain());
        return 0;
    }
}
