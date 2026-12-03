package cfucli.cli;

import module java.base;
import cfucli.node.*;
import cfucli.relay.*;
import picocli.CommandLine.*;

/** Google Drive as a file route: a large file that magic-wormhole could not carry goes, encrypted,
 *  through the sender's own Drive. Connecting asks Google for drive.file only: cfucli sees just the
 *  files it creates itself, and deletes each one once the far end has it. */
@Command(name = "drive", description = "Connect Google Drive as a route for large files (encrypted, deleted after use).",
        subcommands = {DriveConnectCmd.class, DriveStatusCmd.class, DriveDisconnectCmd.class})
public final class DriveCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        return new DriveStatusCmd().call();
    }
}

@Command(name = "connect", description = "Give cfucli access to the files it creates in your Google Drive (opens the browser).")
final class DriveConnectCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--no-browser", description = "only print the link")
    boolean noBrowser;

    @Option(names = "--minutes", description = "how long to wait for the browser (default: ${DEFAULT-VALUE})")
    int minutes = 10;

    @Override
    public Integer call() throws Exception {
        var account = AccountStore.load().orElse(null);
        if (account == null) {
            Out.err("cfucli: sign in first (cfucli login); Drive is connected to the account you sign in with.");
            return Exits.USAGE;
        }
        var c = new DriveConnect(account);
        var link = c.start();
        var opened = !noBrowser && SignIn.openBrowser(link);
        Out.line((opened ? "Finish in the browser. If it did not open, open this link" : "Open this link") + ":");
        Out.line("  " + link);
        c.await(Duration.ofMinutes(minutes));
        Out.line("Google Drive connected for " + account.email() + ". Large files can now go through it when the wormhole cannot.");
        return 0;
    }
}

@Command(name = "status", description = "Whether this machine can send through Google Drive.")
final class DriveStatusCmd implements Callable<Integer> {

    @Mixin CommonOpts opts = new CommonOpts();

    @Override
    public Integer call() {
        var missing = DriveAuth.missing();
        Out.line(missing == null ? "Google Drive is connected on this machine (" + DriveAuth.path() + ")." : "Not usable: " + missing + ".");
        return 0;
    }
}

@Command(name = "disconnect", description = "Forget the Drive access on this machine.")
final class DriveDisconnectCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() throws Exception {
        DriveAuth.forget();
        Out.line("Drive access removed from this machine. To revoke it at Google too: https://myaccount.google.com/permissions");
        return 0;
    }
}
