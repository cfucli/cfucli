package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Opens the vault in the node: the machine key, contacts, and later access passwords and
 *  approvals, with the passphrase. Another cfucli that has it open never hands its key to a
 *  terminal (audit H1: only to a window an open cfucli window started itself). The first time it
 *  creates the vault, asking the new passphrase twice. */
@Command(name = "unlock", description = "Unlock cfucli with your passphrase (the first time: choose one).")
public final class UnlockCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--test-vault", description = "When this makes the vault: make it a TEST vault, which a java agent may sit in the process of. For scripts and test runners only; never for a vault that holds anything real.")
    boolean testVault;

    @Override
    public Integer call() {
        if (testVault && !cfucli.node.AgentRefusal.commandLineAgentHere()) {
            Out.err("cfucli: --test-vault is for test runners that start this cli with a java agent on its command line; not here.");
            return Exits.USAGE;
        }
        var st = opts.client().call("vault", Map.of(), Duration.ofSeconds(10));
        if (st.path("unlocked").asBoolean()) {
            Out.line("Already unlocked. Machine key " + st.path("fingerprint").asText());
            return 0;
        }
        if (st.hasNonNull("refused")) {
            Out.err("cfucli: " + st.path("refused").asText());
            return Exits.REFUSED;
        }
        var create = !st.path("exists").asBoolean();
        var pass = create ? Passphrase.askNew("New passphrase (10 characters or more; it cannot be recovered): ", opts.stdin) : Passphrase.ask("Passphrase: ", opts.stdin);
        if (pass == null) return Exits.USAGE;
        com.fasterxml.jackson.databind.JsonNode r;
        try {
            r = opts.client().call("unlock", Map.of("passphrase", new String(pass), "create", create, "test", create && testVault),Duration.ofMinutes(1));
        } catch (cfucli.node.NodeException e) {
            if (create) throw e;
            Out.err("cfucli: " + e.getMessage());
            Out.err("cfucli: forgotten it? cfucli vault reset --forgot --yes starts again with a new vault (see cfucli vault reset --help).");
            return Exits.REFUSED;
        } finally {
            Arrays.fill(pass, '\0');
        }
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        Out.line((create ? "Vault created and unlocked." : "Unlocked.") + " Machine key " + r.path("fingerprint").asText());
        if (create) Out.line("A forgotten passphrase cannot be recovered: everything in the vault would be lost. Keep it safe.");
        return 0;
    }
}
