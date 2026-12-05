package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

@Command(name = "vault", description = "This machine's vault: status, its public key, or reset.",
        subcommands = {VaultKeyCmd.class, VaultPassphraseCmd.class, VaultResetCmd.class})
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
        else Out.line("Unlocked. Machine key " + r.path("fingerprint").asText());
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

    @Option(names = "--passphrase-stdin", description = "read both passphrases from stdin, one per line")
    boolean stdin;

    @Override
    public Integer call() {
        var old = Passphrase.ask("Current passphrase: ", stdin);
        if (old == null) return Exits.USAGE;
        var fresh = Passphrase.askNew("New passphrase (6 characters or more; it cannot be recovered): ", stdin);
        if (fresh == null) return Exits.USAGE;
        opts.client().call("vault", Map.of("do", "passphrase", "passphrase", new String(old), "newPassphrase", new String(fresh)),
                Duration.ofMinutes(1));
        Out.line("Passphrase changed.");
        return 0;
    }
}

@Command(name = "reset", description = "Throw the vault away and start again: contacts, access passwords, approvals and the machine key are lost.")
final class VaultResetCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--yes", description = "really do it")
    boolean yes;

    @Option(names = "--passphrase-stdin", description = "read the passphrase from stdin")
    boolean stdin;

    @Override
    public Integer call() {
        if (!yes) {
            Out.err("cfucli: this loses everything in the vault, and every contact must pin the new key. Add --yes.");
            return Exits.USAGE;
        }
        var pass = Passphrase.ask("Passphrase: ", stdin);
        if (pass == null) return Exits.USAGE;
        var r = opts.client().call("vault", Map.of("do", "reset", "passphrase", new String(pass)), Duration.ofMinutes(1));
        Out.line("Old vault moved to " + r.path("movedTo").asText() + ". cfucli unlock creates a new one.");
        return 0;
    }
}
