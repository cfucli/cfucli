package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.VaultForget;
import picocli.CommandLine.*;

@Command(name = "vault", description = "This machine's vault: status, its public key, or reset.",
        subcommands = {VaultKeyCmd.class, VaultPassphraseCmd.class, VaultResetCmd.class, VaultMarkTestCmd.class})
public final class VaultCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = opts.client().call("vault", Map.of(), Duration.ofSeconds(10));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        if (!r.path("exists").asBoolean()) Out.line("No vault yet: cfucli unlock creates one.");
        else if (!r.path("unlocked").asBoolean()) Out.line("Locked: cfucli unlock.");
        else Out.line("Unlocked. Machine key " + r.path("fingerprint").asText() + (r.path("testVault").asBoolean() ? "  TEST VAULT" : ""));
        return 0;
    }
}

@Command(name = "mark-test", description = {
        "Mark this vault as a TEST vault, for good: a java agent may then sit in the process of a cfucli that opens it (test runners need that to press keys on a machine with no hand).",
        "Asks the passphrase. Never do this to a vault that holds anything real: there is no way back."})
final class VaultMarkTestCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        if (!cfucli.node.AgentRefusal.commandLineAgentHere()) {
            Out.err("cfucli: mark-test is for test runners that start this cli with a java agent on its command line; not here.");
            return Exits.USAGE;
        }
        var pass = Passphrase.ask("Passphrase: ", opts.stdin);
        if (pass == null) return Exits.USAGE;
        try {
            opts.client().call("vault", Map.of("do", "mark-test", "passphrase", new String(pass)), Duration.ofMinutes(1));
        } finally {
            Arrays.fill(pass, '\0');
        }
        Out.line("Marked: this is now a TEST vault.");
        return 0;
    }
}

@Command(name = "key", description = "Print this machine's public key and fingerprint, to give to someone who pins it as a contact.")
final class VaultKeyCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = opts.client().call("vault", Map.of(), Duration.ofSeconds(10));
        if (!r.path("unlocked").asBoolean()) {
            Out.err("cfucli: locked; run cfucli unlock first.");
            return Exits.USAGE;
        }
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        Out.line(r.path("publicKey").asText());
        Out.line("fingerprint " + r.path("fingerprint").asText());
        return 0;
    }
}

@Command(name = "passphrase", description = "Change the passphrase (asks the current one, then the new one twice).")
final class VaultPassphraseCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;


    @Override
    public Integer call() {
        var old = Passphrase.ask("Current passphrase: ", opts.stdin);
        if (old == null) return Exits.USAGE;
        var fresh = Passphrase.askNew("New passphrase (10 characters or more; it cannot be recovered): ", opts.stdin);
        if (fresh == null) return Exits.USAGE;
        opts.client().call("vault", Map.of("do", "passphrase", "passphrase", new String(old), "newPassphrase", new String(fresh)),
                Duration.ofMinutes(1));
        Out.line("Passphrase changed.");
        return 0;
    }
}

@Command(name = "reset", description = {
        "Start again with a new vault: your sign-in, contacts (with the access passwords and approvals you gave them) and this machine's key are lost.",
        "After it this machine has a NEW key, so every contact must add it again before you can reach each other. Settings, recorded sessions and other files stay.",
        "The old vault is moved aside, still locked under the old passphrase, not deleted. cfucli unlock then creates a new one.",
        "With the passphrase: cfucli vault reset --yes. Passphrase forgotten: cfucli vault reset --forgot --yes in a terminal, where you type the word reset (no passphrase; only while no cfucli on this machine is unlocked). The window's unlock screen does the same (F4  Forgot passphrase)."})
final class VaultResetCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--yes", description = "really do it")
    boolean yes;

    @Option(names = "--forgot", description = "the passphrase is forgotten: start again without it")
    boolean forgot;


    @Override
    public Integer call() {
        if (!yes) {
            Out.err("cfucli: this loses your sign-in, contacts and this machine's key, and every contact must add this machine again. Add --yes.");
            return Exits.USAGE;
        }
        JsonNode r;
        if (forgot) {
            // A person types the word here (audit M2): a program that may only run cfucli cannot start again for them.
            var c = System.console();
            if (c == null || !c.isTerminal() || opts.stdin) {
                Out.err("cfucli: starting again without the passphrase is done where a person types: in a terminal, or with F4 on the cfucli window's unlock screen.");
                return Exits.USAGE;
            }
            var word = c.readLine("Type reset to start again without the passphrase: ");
            if (word == null || !word.strip().equalsIgnoreCase("reset")) {
                Out.err("cfucli: not reset; nothing changed.");
                return Exits.USAGE;
            }
            r = VaultForget.fromThisProcess();
        } else {
            var pass = Passphrase.ask("Passphrase: ", opts.stdin);
            if (pass == null) return Exits.USAGE;
            r = opts.client().call("vault", Map.of("do", "reset", "passphrase", new String(pass)), Duration.ofMinutes(1));
        }
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        Out.line("Started again: the old vault is kept, still locked, as " + r.path("movedTo").asText() + ".");
        if (!r.path("stoppedNodes").isEmpty()) Out.line("Stopped, because they held the old vault open: " + r.path("stoppedNodes"));
        if (!r.path("notStopped").isEmpty()) Out.err("cfucli: could not stop " + r.path("notStopped") + ", which hold the old vault open: close them.");
        Out.line("Next: cfucli unlock chooses a new passphrase, cfucli login signs in again, and every contact must add this machine's new key (cfucli vault key).");
        return 0;
    }
}
