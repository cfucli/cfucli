package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

/** The host half of the soak: a session over the Worker relay only, reached through its own
 *  {@link FaultProxy} whose control port {@link SoakViewer} drives. Writes the session id and
 *  password to {@code <user.home>/soak-session.txt}, then logs heap and link retries each minute
 *  until killed. Args: worker host:port, proxy control port. */
public final class SoakHost {

    public static void main(String[] a) throws Exception {
        ScratchHome.require();
        var t = a[0].split(":");
        cfucli.relay.DevSignIn.ensure("http://" + t[0] + ":" + t[1], "probe@example.org");
        var proxy = new FaultProxy(0, t[0], Integer.parseInt(t[1]));
        SoakControl.serve(proxy, Integer.parseInt(a[1]));
        var settings = new Settings().lanDirect(false).warren(false);
        var host = HostSession.start(RecordDb.open("soak-host").db(), "soak-host", Platform.defaultShell(), null,
                WorkerTransport.open("http://127.0.0.1:" + proxy.port()), "relay", settings, ConsentGate.PASSWORD_IS_CONSENT);
        var home = Path.of(System.getProperty("user.home"));
        Files.writeString(home.resolve("soak-session.txt"), host.sessionId() + " " + host.password());
        var log = home.resolve("soak-host.log");
        while (true) {
            Thread.sleep(60_000);
            var l = host.link;
            SoakControl.append(log, Instant.now() + " heapMB " + SoakControl.heapMb() + " sendRetries "
                    + (l == null ? "-" : l.sendRetries() + " " + l.gapStats()) + " proxy " + proxy.command("status"));
        }
    }
}
