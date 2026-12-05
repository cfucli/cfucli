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
        if (a.length > 0) cfucli.relay.DevSignIn.ensure(a[0], "probe@example.org");
        RelayTransport hostRelay = a.length > 0 ? WorkerTransport.open(a[0]) : new StandInRelay();
        RelayTransport viewerRelay = a.length > 0 ? WorkerTransport.open(a[0]) : hostRelay;
        System.out.println("relay: " + (a.length > 0 ? "Worker at " + a[0] : "stand-in"));
        var db = RecordDb.open("warren-probe").db();
        var shell = Platform.defaultShell();
        var host = HostSession.start(db, "warren-probe", shell, null, hostRelay, "relay",
                new Settings().lanDirect(false), ConsentGate.PASSWORD_IS_CONSENT);
        host.onActivity(n -> System.out.println("  [host] " + n));
        var viewer = ViewerSession.join(viewerRelay, viewerDb(), host.sessionId(), host.password(), "relay", new Settings());
        viewer.onActivity(n -> System.out.println("  [viewer] " + n));

        check("joined over the relay", !viewer.transport.direct());
        check("moved onto warren", waitFor(Duration.ofSeconds(60), () -> viewer.path().startsWith("warren")));
        System.out.println("  path: " + viewer.path() + "; host sees " + host.linkTransportName() + ", " + host.warrenPath());
        exec(viewer, "over warren");

        viewer.warren.end.dilation().dropConnection();
        exec(viewer, "after a dropped warren connection");
        check("still on warren after the drop", viewer.path().startsWith("warren"));

        put(viewer, "20 MiB over warren", 20, null);
        put(viewer, "20 MiB with a dropped connection in the middle", 20, () -> viewer.warren.end.dilation().dropConnection());
        commandsDuringGet(viewer);

        var started = System.nanoTime();
        viewer.warren.end.dilation().close();
        check("fell back to the relay", waitFor(Duration.ofSeconds(60), () -> !viewer.transport.direct()));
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

    static void put(ViewerSession v, String what, int mib, Runnable midway) throws Exception {
        var home = Path.of(System.getProperty("user.home"));
        var src = home.resolve("src-" + mib + ".bin");
        var bytes = new byte[mib << 20];
        new Random(mib).nextBytes(bytes);
        Files.write(src, bytes);
        var dest = home.resolve("dest-" + System.nanoTime() + ".bin");
        if (midway != null) Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
            }
            midway.run();
        });
        var t = System.nanoTime();
        var r = v.files().put(src.toString(), dest.toString(), null, true, Duration.ofMinutes(3));
        var secs = (System.nanoTime() - t) / 1e9;
        var same = Files.exists(dest) && Arrays.equals(sha(src), sha(dest));
        check(String.format("%s: %s, %.1f s, %.1f MiB/s", what, r.path("route").asText(r.toString()), secs, mib / secs), same);
    }

    /** The host sends a file while the viewer keeps running commands: the session must stay responsive. */
    static void commandsDuringGet(ViewerSession v) throws Exception {
        var home = Path.of(System.getProperty("user.home"));
        var src = home.resolve("src-20.bin");
        var dest = home.resolve("got-" + System.nanoTime() + ".bin");
        var get = Thread.ofVirtual().start(() -> v.files().get(src.toString(), dest.toString(), null, true, Duration.ofMinutes(3)));
        var worst = 0L;
        while (get.isAlive()) {
            var t = System.nanoTime();
            var r = v.exec("echo during", null, Duration.ofSeconds(30), null);
            if (r.stdout() == null || !r.stdout().contains("during")) worst = Long.MAX_VALUE;
            else worst = Math.max(worst, (System.nanoTime() - t) / 1_000_000);
            Thread.sleep(500);
        }
        check("commands while the host sends 20 MiB: slowest " + worst + " ms", worst < 1000);
        check("the 20 MiB the host sent arrived whole", Files.exists(dest) && Arrays.equals(sha(src), sha(dest)));
    }

    static byte[] sha(Path p) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p));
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
