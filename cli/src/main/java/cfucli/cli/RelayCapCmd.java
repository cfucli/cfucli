package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** The largest file the relay will carry. Large files go by wormhole or Drive; the relay is the last
 *  way, for small ones, so the cap can be raised but never past {@link RelayCap#MAX_MB}. */
@Command(name = "cap", description = "Show or set the largest file the relay carries (MB; default 5, at most 20).")
final class RelayCapCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "the new cap in MB")
    Integer mb;

    @Override
    public Integer call() {
        if (mb == null) {
            Out.line("relayFileCapMb = " + RelayCap.mb(SettingsStore.load()) + " (default " + RelayCap.DEFAULT_MB
                     + ", at most " + RelayCap.MAX_MB + ")");
            return 0;
        }
        var no = RelayCap.refusal(mb);
        if (no != null) {
            Out.err("cfucli: " + no);
            return Exits.USAGE;
        }
        SettingsStore.update(s -> s.relayFileCapMb(mb));
        Out.line("relayFileCapMb = " + mb + " in " + SettingsStore.path() + " (a running node picks it up on its next transfer)");
        return 0;
    }
}
