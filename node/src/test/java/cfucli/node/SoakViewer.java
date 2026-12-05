package cfucli.node;

import module java.base;
import cfucli.relay.*;

import static cfucli.node.WarrenSessionProbe.viewerDb;

/** The viewer half of the soak: joins the session {@link SoakHost} wrote down, through its own
 *  {@link FaultProxy}, and keeps it busy for the given time - counted commands back to back and a
 *  1 MiB file every five minutes - while both proxies are cut or stalled at random. Logs a line a
 *  minute and a summary. Args: worker host:port, host control port, host's home, seconds. */
public final class SoakViewer {

    public static void main(String[] a) throws Exception {
        ScratchHome.require();
        var t = a[0].split(":");
        cfucli.relay.DevSignIn.ensure("http://" + t[0] + ":" + t[1], "probe@example.org");
        var hostControl = Integer.parseInt(a[1]);
        var session = Files.readString(Path.of(a[2], "soak-session.txt")).trim().split(" ");
        var seconds = Long.parseLong(a[3]);
        var log = Path.of(System.getProperty("user.home"), "soak-viewer.log");
        var stats = new SoakStats();
        try (var proxy = new FaultProxy(0, t[0], Integer.parseInt(t[1]))) {
            var viewer = ViewerSession.join(WorkerTransport.open("http://127.0.0.1:" + proxy.port()), viewerDb(),
                    session[0], session[1], "relay", new Settings().lanDirect(false).warren(false));
            var end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
            var chaos = Thread.ofPlatform().daemon().start(() -> SoakChaos.run(proxy, hostControl, stats, log));
            var nextFile = System.nanoTime();
            var nextLog = System.nanoTime() + 60_000_000_000L;
            while (System.nanoTime() < end) {
                stats.counted(viewer);
                if (System.nanoTime() >= nextFile) {
                    stats.file(viewer);
                    nextFile = System.nanoTime() + Duration.ofMinutes(5).toNanos();
                }
                if (System.nanoTime() >= nextLog) {
                    SoakControl.append(log, Instant.now() + " " + stats.line() + " heapMB " + SoakControl.heapMb()
                            + " sendRetries " + viewer.link.sendRetries() + " " + viewer.link.gapStats());
                    nextLog = System.nanoTime() + 60_000_000_000L;
                }
            }
            chaos.interrupt();
            proxy.stall(false);
            SoakControl.send(hostControl, "unstall");
            SoakControl.append(log, "SUMMARY " + stats.summary());
            viewer.close();
        }
        System.exit(0);
    }
}
