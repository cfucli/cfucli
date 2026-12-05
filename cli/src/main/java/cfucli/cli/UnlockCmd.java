package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Opens the vault in the node: the machine key, contacts, and later access passwords and
 *  approvals. The first time it creates the vault, asking the new passphrase twice. */
@Command(name = "unlock", description = "Unlock cfucli with your passphrase (the first time: choose one).")
public final class UnlockCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--passphrase-stdin", description = "read the passphrase from stdin, one per line (for scripts)")
    boolean stdin;

    @Override
    public Integer call() {
        var st = opts.client().call("vault", Map.of(), Duration.ofSeconds(10));
        if (st.path("unlocked").asBoolean()) {
            Out.line("Already unlocked. Machine key " + st.path("fingerprint").asText());
            return 0;
        }
        var create = !st.path("exists").asBoolean();
        var pass = create ? Passphrase.askNew("New passphrase (6 characters or more; it cannot be recovered): ", stdin) : Passphrase.ask("Passphrase: ", stdin);
        if (pass == null) return Exits.USAGE;
        var r = opts.client().call("unlock", Map.of("passphrase", new String(pass), "create", create), Duration.ofMinutes(1));
        Arrays.fill(pass, '\0');
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        Out.line((create ? "Vault created and unlocked." : "Unlocked.") + " Machine key " + r.path("fingerprint").asText());
        if (create) Out.line("A forgotten passphrase cannot be recovered: everything in the vault would be lost. Keep it safe.");
        return 0;
    }
}
