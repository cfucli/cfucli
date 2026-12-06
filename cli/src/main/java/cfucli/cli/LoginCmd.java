package cfucli.cli;

import module java.base;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** Sign this machine in with a Google account, so it can join groups and be asked to connect by
 *  the people in them. Signing in is optional: without it, sessions still work by id and password. */
@Command(name = "login", description = "Sign this machine in with Google (opens the browser), for groups and connect requests.")
public final class LoginCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "your email, as a hint for Google's account picker (optional)")
    String email;

    @Option(names = "--name", description = "what this computer is called in your account (default: the computer name)")
    String name;

    @Option(names = "--url", description = "the rendezvous to sign in to (default: the one this machine uses)")
    String url;

    @Option(names = "--no-browser", description = "only print the link (for a machine with no browser, or to open it on a phone)")
    boolean noBrowser;

    @Option(names = "--passphrase-stdin", description = "read the vault passphrase from stdin")
    boolean stdin;

    @Option(names = "--minutes", description = "how long to wait for the browser sign-in (default: ${DEFAULT-VALUE})")
    int minutes = 10;

    @Override
    public Integer call() {
        var base = url != null ? url : Rendezvous.resolve(SettingsStore.load()).map(RendezvousAddress::url)
                .orElseThrow(() -> new IllegalStateException("no Cloudflare rendezvous is configured or live yet;"
                        + " give one with --url, or set rendezvousUrl in " + SettingsStore.path()));
        var machine = name != null ? name : computerName();
        var signIn = new SignIn(base);
        var link = signIn.start(email, machine);
        var opened = !noBrowser && SignIn.openBrowser(link);
        Out.line((opened ? "Finish signing in in the browser. If it did not open, open this link" : "Open this link")
                + " (a phone is fine):");
        Out.line("  " + link);
        var account = signIn.await(Duration.ofMinutes(minutes));
        // Kept in the vault, by the node; storing a sign-in asks the passphrase. On a machine with no
        // vault yet, this is where it is made: choosing the passphrase twice, as unlock would, rather
        // than failing after the browser step (seen 2026-12-05 on a first sign-in from the window).
        var vault = opts.client().call("vault", Map.of(), Duration.ofSeconds(30));
        var create = !vault.path("exists").asBoolean(false);
        // An unlocked vault needs no passphrase to keep the sign-in: only a vault to make or to open does.
        if (create || !vault.path("unlocked").asBoolean(false)) {
            var pass = create
                    ? Passphrase.askNew("No vault yet: choose a passphrase to keep your sign-in in (6 characters or more; it cannot be recovered): ", stdin)
                    : Passphrase.ask("Passphrase (to keep the sign-in in the vault): ", stdin);
            if (pass == null) return Exits.USAGE;
            opts.client().call("unlock", Map.of("passphrase", new String(pass), "create", create), Duration.ofMinutes(1));
            Arrays.fill(pass, '\0');
            if (create) Out.line("Vault created. A forgotten passphrase cannot be recovered: keep it safe.");
        }
        var save = new LinkedHashMap<String, Object>(Map.of("do", "save"));
        for (var f : Account.FIELDS) {
            var v = account.getPropertyByName(f.name());
            if (v != null) save.put(f.name(), v.toString());
        }
        opts.client().call("account", save, Duration.ofMinutes(1));
        SettingsStore.update(s -> s.presenceAvailable(true));
        if (opts.json) {
            var n = LocalWire.obj().put("email", account.email()).put("machine", account.machine()).put("url", account.url());
            Out.json(n);
            return 0;
        }
        Out.line("Signed in as " + account.email() + " on \"" + account.machine() + "\".");
        Out.line("This machine is now online to your groups (turn that off with: cfucli available off).");
        Out.line("Next: create a group (cfucli group create <name>) or join one (cfucli group join <code>).");
        return 0;
    }

    static String computerName() {
        var n = System.getenv(Platform.isWindows() ? "COMPUTERNAME" : "HOSTNAME");
        if (n == null || n.isBlank()) {
            try {
                n = InetAddress.getLocalHost().getHostName();
            } catch (IOException e) {
                n = "computer";
            }
        }
        return n.toLowerCase();
    }
}

@Command(name = "logout", description = "Sign this machine out: it leaves its groups' online lists until you sign in again.")
final class LogoutCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--delete-account", description = "also delete your whole account: every machine, every membership")
    boolean deleteAccount;

    @Override
    public Integer call() {
        var st = opts.client().call("account", Map.of(), Duration.ofSeconds(10));
        if (!st.path("signedIn").asBoolean()) {
            Out.line(st.path("unlocked").asBoolean() ? "This machine is not signed in." : "cfucli is locked: run cfucli unlock first.");
            return 0;
        }
        var email = st.path("email").asText();
        try {
            opts.client().call("dir", Map.of("op", deleteAccount ? "deleteAccount" : "signOut"), Duration.ofSeconds(30));
        } catch (RuntimeException e) {
            Out.err("The rendezvous was not told (" + e.getMessage() + "); the sign-in is removed from this machine anyway.");
        }
        opts.client().call("account", Map.of("do", "forget"), Duration.ofSeconds(10));
        SettingsStore.update(s -> s.presenceAvailable(false));
        Out.line(deleteAccount ? "Account " + email + " deleted." : "Signed out " + email + " on this machine.");
        return 0;
    }
}
