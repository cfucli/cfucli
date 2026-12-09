package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Opens the vault in the node: the machine key, contacts, and later access passwords and
 *  approvals. When another cfucli on this machine has it open, that one is asked first, and its
 *  window approves (F2) instead of the passphrase being typed again; --ask-passphrase skips that.
 *  The first time it creates the vault, asking the new passphrase twice. */
@Command(name = "unlock", description = "Unlock cfucli: approved in an open cfucli window, or with your passphrase (the first time: choose one).")
public final class UnlockCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var st = opts.client().call("vault", Map.of(), Duration.ofSeconds(10));
        if (st.path("unlocked").asBoolean()) {
            Out.line("Already unlocked. Machine key " + st.path("fingerprint").asText());
            return 0;
        }
        var create = !st.path("exists").asBoolean();
        if (!create && !opts.askPassphrase && !opts.stdin) {
            Out.err("cfucli: asking another cfucli on this machine to open the vault here; approve it in its window (F2).");
            var d = opts.client().onWaiting(w -> {}).call("unlock", Map.of("delegate", true), cfucli.node.NodeClient.APPROVAL_WAIT.plusMinutes(1));
            if (d.path("unlocked").asBoolean()) {
                Out.line("Unlocked (approved in the cfucli window). Machine key " + d.path("fingerprint").asText());
                return 0;
            }
            Out.err("cfucli: no cfucli window approved it; the passphrase instead.");
        }
        var pass = create ? Passphrase.askNew("New passphrase (6 characters or more; it cannot be recovered): ", opts.stdin) : Passphrase.ask("Passphrase: ", opts.stdin);
        if (pass == null) return Exits.USAGE;
        com.fasterxml.jackson.databind.JsonNode r;
        try {
            r = opts.client().call("unlock", Map.of("passphrase", new String(pass), "create", create), Duration.ofMinutes(1));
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
