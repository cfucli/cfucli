package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

import static cfucli.node.WarrenSessionProbe.*;

/** A host and a viewer over the Worker relay only (no warren, no LAN), each through its own
 *  {@link FaultProxy}, put through the failures a laptop meets: a cut in the middle of a command, a
 *  silent stall under a parked read, cuts during a file transfer, the Worker unreachable at start.
 *  Every command's output must arrive whole and once, every file byte for byte. Run with a scratch home:
 *  {@code mvn -pl node exec:java -Dexec.classpathScope=test -Dexec.mainClass=cfucli.node.RelayDropProbe -Duser.home=<scratch> -Dexec.args=127.0.0.1:8787} */
public final class RelayDropProbe {

    public static void main(String[] a) throws Exception {
        ScratchHome.require();
        var t = (a.length > 0 ? a[0] : "127.0.0.1:8787").split(":");
        cfucli.relay.DevSignIn.ensure("http://" + t[0] + ":" + t[1], "probe@example.org");
        try (var hp = new FaultProxy(0, t[0], Integer.parseInt(t[1])); var vp = new FaultProxy(0, t[0], Integer.parseInt(t[1]))) {
            unreachableAtStart(vp);
            var settings = new Settings().lanDirect(false).warren(false);
            var host = HostSession.start(RecordDb.open("drop-probe").db(), "drop-probe", Platform.defaultShell(), null,
                    WorkerTransport.open(url(a, hp)), "relay", settings, ConsentGate.PASSWORD_IS_CONSENT);
            var viewer = ViewerSession.join(WorkerTransport.open(url(a, vp)), viewerDb(),
                    host.sessionId(), host.password(), "relay", new Settings().lanDirect(false).warren(false));
            host.onActivity(n -> System.out.println("  [host] " + n));
            viewer.onActivity(n -> System.out.println("  [viewer] " + n));
            exec(viewer, "before any fault");
            if (a.length > 1 && !a[1].equals("full")) {
                relayPut(viewer, "no fault", () -> {});
                System.exit(0);
            }

            counted(viewer, "host's socket cut mid-command", () -> hp.cut());
            counted(viewer, "viewer's socket cut mid-command", () -> vp.cut());
            counted(viewer, "both cut mid-command", () -> { hp.cut(); vp.cut(); });

            Thread.sleep(3000);
            vp.stall(true);
            hp.stall(true);
            Thread.sleep(25_000);
            hp.stall(false);
            vp.stall(false);
            var t0 = System.nanoTime();
            exec(viewer, "after a 25 s silent stall under the parked reads");
            System.out.printf("  first command after the stall: %.1f s%n", (System.nanoTime() - t0) / 1e9);

            if (a.length > 1) relayPut(viewer, "no fault", () -> {});
            relayPut(viewer, "6 cuts", () -> {
                for (var i = 0; i < 6; i++) {
                    nap(Duration.ofSeconds(1));
                    hp.cut();
                    vp.cut();
                }
            });
            System.out.println("  viewer send retries " + viewer.link.sendRetries() + "; proxies " + hp.command("status") + " / " + vp.command("status"));
            viewer.close();
            host.close();
            RecordDb.shutdown();
        }
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** A command that prints 1..200 over about four seconds, with a fault at one second: every line, once, in order. */
    static void counted(ViewerSession v, String what, Runnable fault) {
        var f = Thread.ofVirtual().start(() -> {
            nap(Duration.ofSeconds(1));
            fault.run();
        });
        var r = v.exec("powershell -NoProfile -c \"1..200 | % { $_; Start-Sleep -Milliseconds 20 }\"", null, Duration.ofSeconds(120), null);
        try {
            f.join();
        } catch (InterruptedException ignored) {
        }
        var lines = r.stdout() == null ? List.<String>of() : r.stdout().lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        var want = IntStream.rangeClosed(1, 200).mapToObj(Integer::toString).toList();
        check(what + ": " + lines.size() + " lines" + (lines.equals(want) ? "" : " " + diff(lines)), lines.equals(want));
    }

    static String diff(List<String> got) {
        var seen = new HashMap<String, Integer>();
        got.forEach(s -> seen.merge(s, 1, Integer::sum));
        var lost = IntStream.rangeClosed(1, 200).filter(i -> !seen.containsKey(Integer.toString(i))).count();
        var dup = seen.values().stream().filter(n -> n > 1).count();
        return "(lost " + lost + ", duplicated " + dup + ")";
    }

    static void relayPut(ViewerSession v, String what, Runnable faults) throws Exception {
        var home = Path.of(System.getProperty("user.home"));
        var src = home.resolve("src-3.bin");
        var bytes = new byte[3 << 20];
        new Random(3).nextBytes(bytes);
        Files.write(src, bytes);
        var dest = home.resolve("dest-" + System.nanoTime() + ".bin");
        var f = Thread.ofVirtual().start(faults);
        var t = System.nanoTime();
        var r = v.files().put(src.toString(), dest.toString(), FileRoute.RELAY, true, Duration.ofMinutes(5));
        f.join();
        var same = Files.exists(dest) && Arrays.equals(sha(src), sha(dest));
        check(String.format("3 MiB over the relay, %s: %s, %.1f s", what, r.path("route").asText(r.toString()),
                (System.nanoTime() - t) / 1e9), same);
    }

    static void exec(ViewerSession v, String when) {
        var t = System.nanoTime();
        var r = v.exec("echo drop-probe", null, Duration.ofSeconds(30), null);
        var ok = r.stdout() != null && r.stdout().contains("drop-probe");
        check(String.format("command runs %s (%.0f ms)", when, (System.nanoTime() - t) / 1e6) + (ok ? "" : " " + r), ok);
    }

    static String url(String[] a, FaultProxy p) {
        return a.length > 1 && a[1].equals("noproxy") ? "http://" + a[0] : "http://127.0.0.1:" + p.port();
    }

    static void nap(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void unreachableAtStart(FaultProxy p) {
        p.refuse(true);
        try {
            var s = new Settings().rendezvousUrl("http://127.0.0.1:" + p.port())
                    .transportPreference(TransportPreference.CLOUDFLARE_ONLY.name());
            TransportFactory.open(s).transport().close();
            check("Worker unreachable at start: refused", false);
        } catch (RuntimeException e) {
            System.out.println("  message: " + e.getMessage());
            check("Worker unreachable at start: a clear message", e.getMessage().contains("cloudflare"));
        } finally {
            p.refuse(false);
        }
    }
}
