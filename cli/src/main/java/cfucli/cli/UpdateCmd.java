package cfucli.cli;

import module java.base;
import cfucli.relay.Platform;
import cfucli.relay.SelfJvm;
import jarrunner.jr.apputils.JrApp;
import jarrunner.jr.apputils.UpdateResult;
import jarrunner.jr.apputils.Updater;
import picocli.CommandLine.*;

/** Replaces this cfucli exe with the newest release, through jr (-Xjr:update): jr reads the update file named in the
 *  config it carries, checks the download's sha256 and swaps the exe, even while it runs. What cfucli adds around it:
 *  running nodes are stopped first, so the next command starts on the new code, and the new exe is run once so it
 *  fetches its jar now rather than on first use. */
@Command(name = "update", description = "Update cfucli to the newest release. The new version runs from the next command.")
final class UpdateCmd implements Callable<Integer> {

    public static final String SITE = "https://cfucli.github.io";

    @Option(names = "--check", description = "only say whether a newer release is out")
    boolean checkOnly;

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "usage for this verb")
    boolean help;

    @Override
    public Integer call() throws Exception {
        var exe = JrApp.exe();
        if (exe.isEmpty()) {
            Out.err("cfucli: update replaces the cfucli exe, and this cfucli was not started from one.");
            Out.err("Download the newest from " + SITE);
            return Exits.USAGE;
        }
        var check = Updater.run(false, true);
        Out.line(check.message());
        if (check.status() != UpdateResult.Status.NEWER || checkOnly) return check.ok() ? Exits.OK : Exits.FAILED;

        var wasApp = RunningNodes.appRunning();
        if (wasApp) RunningNodes.markRestart();
        for (var node : RunningNodes.stopAll()) Out.line("stopped node '" + node + "' so it restarts on the new version");
        var r = Updater.update(); // jr shows its progress and its result on stderr
        if (!r.updated()) {
            if (wasApp) restartApp(exe.get());
            return r.ok() ? Exits.OK : Exits.FAILED;
        }

        Out.line("fetching the new cfucli jar (about 90 MB) so the next command starts at once");
        var warm = new ProcessBuilder(exe.get().toString(), "-Xjr:yes", "-Xjr:aot=false", "-V")
                .redirectInput(ProcessBuilder.Redirect.from(new File(Platform.isWindows() ? "NUL" : "/dev/null")))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (warm.waitFor() != 0) Out.line("the new version will fetch its jar on its first run instead");
        if (wasApp) restartApp(exe.get());
        Out.line("updated to " + r.latest());
        return Exits.OK;
    }

    /** The app was running, so it runs again on the new version, hidden as when a cli starts it; it ended with the update,
     *  and sessions ended with it. Not waited for: this process may end first, and the app is not its child's business. */
    static void restartApp(Path exe) {
        try {
            Launch.spawn(SelfJvm.viaExe(exe, List.of("window", "--tray", "--background")), "default");
            Out.line("cfucli is starting again in the background");
        } catch (RuntimeException e) {
            Out.err("cfucli: could not start the app again: " + e.getMessage() + ". The next command starts it.");
        } finally {
            RunningNodes.clearRestart();
        }
    }
}
