package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

import static cfucli.node.WarrenSessionProbe.viewerDb;

/** The idle half of the billing measurement: a host and a joined viewer over the Worker relay that
 *  do nothing for the given time, then prove the session still answers. What the Worker counted
 *  meanwhile is read from its log. Args: worker base URL, seconds. */
public final class SoakIdle {

    public static void main(String[] a) throws Exception {
        ScratchHome.require();
        cfucli.relay.DevSignIn.ensure(a[0], "probe@example.org");
        var settings = new Settings().lanDirect(false).warren(false);
        var host = HostSession.start(RecordDb.open("soak-idle").db(), "soak-idle", Platform.defaultShell(), null,
                WorkerTransport.open(a[0]), "relay", settings, ConsentGate.PASSWORD_IS_CONSENT);
        var viewer = ViewerSession.join(WorkerTransport.open(a[0]), viewerDb(), host.sessionId(), host.password(), "relay",
                new Settings().lanDirect(false).warren(false));
        var log = Path.of(System.getProperty("user.home"), "soak-idle.log");
        SoakControl.append(log, Instant.now() + " joined; idle from now");
        var end = System.nanoTime() + Duration.ofSeconds(Long.parseLong(a[1])).toNanos();
        while (System.nanoTime() < end) {
            Thread.sleep(60_000);
            SoakControl.append(log, Instant.now() + " heapMB " + SoakControl.heapMb());
        }
        SoakControl.append(log, Instant.now() + " idle over");
        var r = viewer.exec("echo still-here", null, Duration.ofSeconds(30), null);
        SoakControl.append(log, Instant.now() + " after the idle hour: " + (r.stdout() != null && r.stdout().contains("still-here") ? "answers" : "NO ANSWER " + r));
        viewer.close();
        host.close();
        RecordDb.shutdown();
        System.exit(0);
    }
}
