package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import com.arcadedb.database.*;
import datapotter.arcadedbhelper.InitDoc;
import datapotter.arcadedbhelper.TypeDef;
import cfucli.relay.*;

/** A host and a viewer in one process, meeting over a stand-in relay: the session must move onto
 *  warren, survive a dropped connection there, fall back to the relay when warren is gone, and
 *  keep running commands throughout. Run with a scratch home:
 *  {@code mvn -pl node exec:java -Dexec.classpathScope=test -Dexec.mainClass=cfucli.node.WarrenSessionProbe -Duser.home=<scratch>} */
public final class WarrenSessionProbe {

    static int failed;

    public static void main(String[] a) throws Exception {
        var relay = new StandInRelay();
        var db = RecordDb.open("warren-probe").db();
        var shell = Platform.defaultShell();
        var host = HostSession.start(db, "warren-probe", shell, null, relay, "stand-in relay",
                new Settings().lanDirect(false), ConsentGate.PASSWORD_IS_CONSENT);
        host.onActivity(n -> System.out.println("  [host] " + n));
        var viewer = ViewerSession.join(relay, viewerDb(), host.sessionId(), host.password(), "stand-in relay", new Settings());
        viewer.onActivity(n -> System.out.println("  [viewer] " + n));

        check("joined over the relay", viewer.path().startsWith("relay"));
        check("moved onto warren", waitFor(Duration.ofSeconds(60), () -> viewer.path().startsWith("warren")));
        System.out.println("  path: " + viewer.path() + "; host sees " + host.linkTransportName() + ", " + host.warrenPath());
        exec(viewer, "over warren");

        viewer.warren.end.dilation().dropConnection();
        exec(viewer, "after a dropped warren connection");
        check("still on warren after the drop", viewer.path().startsWith("warren"));

        var started = System.nanoTime();
        viewer.warren.end.dilation().close();
        check("fell back to the relay", waitFor(Duration.ofSeconds(60), () -> viewer.path().startsWith("relay")));
        System.out.printf("  fallback took %.1f s%n", (System.nanoTime() - started) / 1e9);
        exec(viewer, "over the relay after the fallback");

        viewer.close();
        host.close();
        RecordDb.shutdown();
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static Database viewerDb() {
        var f = new DatabaseFactory(Path.of(System.getProperty("user.home"), "viewer-db").toString());
        var d = f.exists() ? f.open() : f.create();
        InitDoc.initDocTypes(d, RecordDb.TYPES.toArray(TypeDef[]::new));
        return d;
    }

    static void exec(ViewerSession v, String when) {
        var t = System.nanoTime();
        var r = v.exec("echo warren-probe", null, Duration.ofSeconds(30), null);
        check(String.format("command runs %s (%.0f ms)", when, (System.nanoTime() - t) / 1e6),
                r.stdout() != null && r.stdout().contains("warren-probe"));
    }

    static boolean waitFor(Duration d, BooleanSupplier ok) throws InterruptedException {
        var end = System.nanoTime() + d.toNanos();
        while (System.nanoTime() < end) {
            if (ok.getAsBoolean()) return true;
            Thread.sleep(200);
        }
        return false;
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }
}
