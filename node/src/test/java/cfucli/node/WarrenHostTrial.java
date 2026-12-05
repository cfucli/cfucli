package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

/** The host half of a two-machine trial: hosts a shell through the given Worker, writes the session
 *  id and password to {@code <dir>/session.txt}, offers two files for the viewer to fetch, and logs
 *  its view of the link every 10 s until stopped. Args: {@code <workerUrl> <dir>}. */
public final class WarrenHostTrial {

    public static void main(String[] a) throws Exception {
        var dir = Files.createDirectories(Path.of(a[1]));
        var log = new TrialLog(dir.resolve("host-log.txt"));
        cfucli.relay.DevSignIn.ensure(a[0], "probe@example.org");
        var relay = WorkerTransport.open(a[0]);
        relay.ping();
        for (var mib : List.of(20, 5)) {
            var f = dir.resolve("trial-" + mib + "M.bin");
            var bytes = new byte[mib << 20];
            new Random(mib).nextBytes(bytes);
            Files.write(f, bytes);
            log.line("file " + f + " sha " + TrialLog.sha(f));
        }
        var db = RecordDb.open("warren-trial-host").db();
        var settings = new Settings().lanDirect(false).idleTimeoutMinutes(90).maxSessionHours(6);
        var host = HostSession.start(db, "warren-trial", Platform.defaultShell(), null, relay, "cloudflare", settings,
                ConsentGate.PASSWORD_IS_CONSENT);
        host.onActivity(n -> log.line("[host] " + n));
        Files.writeString(dir.resolve("session.txt"), host.sessionId() + " " + host.password());
        log.line("hosting " + host.sessionId() + " through " + a[0]);
        while (true) {
            TrialLog.sleep(Duration.ofSeconds(10));
            log.line("status: viewer " + (host.connected() ? "on " + host.linkTransportName() : "none")
                     + (host.warrenPath() == null ? "" : " (" + host.warrenPath() + ")") + " | " + host.waysIn());
        }
    }
}
