package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

import static cfucli.node.WarrenSessionProbe.viewerDb;

/** For a person switching this laptop's network by hand (mobile data to Wi-Fi) during a session:
 *  a host and a viewer here, both over the given Worker and nothing else, run a short command every
 *  two seconds and print each one; the longest gap between two answered commands is the recovery
 *  time. Ends after the given seconds. Args: worker base URL, seconds. */
public final class SwitchProbe {

    public static void main(String[] a) throws Exception {
        ScratchHome.require();
        cfucli.relay.DevSignIn.ensure(a[0], "probe@example.org");
        var off = new Settings().lanDirect(false).warren(false);
        var host = HostSession.start(RecordDb.open("switch-probe").db(), "switch-probe", Platform.defaultShell(), null,
                WorkerTransport.open(a[0]), "relay", off, ConsentGate.PASSWORD_IS_CONSENT);
        var viewer = ViewerSession.join(WorkerTransport.open(a[0]), viewerDb(), host.sessionId(), host.password(), "relay",
                new Settings().lanDirect(false).warren(false));
        var end = System.nanoTime() + Duration.ofSeconds(Long.parseLong(a[1])).toNanos();
        var lastOk = System.nanoTime();
        var worst = 0L;
        var n = 0;
        System.out.println("READY - switch the network now (mobile data to Wi-Fi), then wait");
        while (System.nanoTime() < end) {
            var t = System.nanoTime();
            var r = viewer.exec("echo switch-" + n, null, Duration.ofSeconds(60), null);
            var ok = r.stdout() != null && r.stdout().contains("switch-" + n);
            var now = System.nanoTime();
            if (ok) {
                var gap = (now - lastOk) / 1_000_000;
                worst = Math.max(worst, gap);
                lastOk = now;
            }
            System.out.printf("%s #%d %s in %d ms%n", LocalTime.now().withNano(0), n++, ok ? "ok" : "NO ANSWER (" + r.state() + ")",
                    (now - t) / 1_000_000);
            Thread.sleep(2000);
        }
        System.out.println("longest gap between two answered commands: " + worst / 1000.0 + " s (2 s is no gap)");
        viewer.close();
        host.close();
        RecordDb.shutdown();
        System.exit(0);
    }
}
