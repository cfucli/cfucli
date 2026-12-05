package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;

/** The viewer half of a two-machine trial, meant to be left running while its person changes
 *  networks when the window says so: joins through the Worker, waits for warren, runs commands,
 *  fetches files from the host, and logs the path and ways-in line every 10 s.
 *  Args: {@code <workerUrl> <sessionId> <password> <minutes> <dir> <host file 20M> <host file 5M> [first network] [second network]}. */
public final class WarrenViewerTrial {

    static TrialLog log;
    static ViewerSession v;
    static final String BELL = String.valueOf((char) 7);

    public static void main(String[] a) throws Exception {
        var dir = Files.createDirectories(Path.of(a[4]));
        log = new TrialLog(dir.resolve("viewer-log.txt"));
        var minutes = Integer.parseInt(a[3]);
        cfucli.relay.DevSignIn.ensure(a[0], "probe@example.org");
        var relay = WorkerTransport.open(a[0]);
        relay.ping();
        v = ViewerSession.join(relay, RecordDb.open("warren-trial-viewer").db(), a[1], a[2], "cloudflare", new Settings());
        v.onActivity(n -> log.line("[viewer] " + n));
        log.line("joined over " + v.path());
        var t = System.nanoTime();
        while (!v.path().startsWith("warren") && System.nanoTime() - t < 120e9) TrialLog.sleep(Duration.ofMillis(200));
        log.line(String.format("after %.1f s: %s", (System.nanoTime() - t) / 1e9, v.path()));
        for (var i = 0; i < 3; i++) exec("first-" + i);
        var bigGet = Thread.ofVirtual().start(() -> get(a[5], dir.resolve("got-20M.bin")));
        var end = System.currentTimeMillis() + minutes * 60_000L;
        var tick = 0;
        var said = new HashSet<String>();
        while (System.currentTimeMillis() < end) {
            TrialLog.sleep(Duration.ofSeconds(10));
            tick++;
            var left = (end - System.currentTimeMillis()) / 60_000;
            var elapsed = tick / 6;
            log.line("status: " + v.path() + " | " + v.waysIn());
            if (tick % 3 == 0 || bigGet.isAlive()) exec("tick-" + tick + (bigGet.isAlive() ? "-during-get" : ""));
            if (elapsed >= 4 && said.add("hotspot")) shout("NOW: switch this laptop to the " + (a.length > 7 ? a[7] : "PHONE HOTSPOT") + ", then leave this window open");
            if (elapsed >= 7 && said.add("get5")) get(a[6], dir.resolve("got-5M.bin"));
            if (elapsed >= 10 && said.add("home")) shout("NOW: switch this laptop back to the " + (a.length > 8 ? a[8] : "HOME WI-FI") + ", then leave this window open");
            if (left == 1 && said.add("end")) log.line("about a minute left");
        }
        log.line("done: " + v.path());
        v.close();
        System.exit(0);
    }

    static void shout(String text) {
        System.out.print(BELL + System.lineSeparator().repeat(3));
        for (var i = 0; i < 3; i++) log.line("*************** " + text);
        System.out.print(System.lineSeparator().repeat(3) + BELL);
        System.out.flush();
    }

    static void exec(String what) {
        var t = System.nanoTime();
        try {
            var r = v.exec("echo " + what, null, Duration.ofSeconds(40), null);
            var ok = r.stdout() != null && r.stdout().contains(what);
            log.line(String.format("exec %s %s in %.0f ms over %s", what, ok ? "ok" : "FAILED " + r.state(), (System.nanoTime() - t) / 1e6, v.path()));
        } catch (RuntimeException e) {
            log.line("exec " + what + " FAILED: " + e.getMessage());
        }
    }

    static void get(String remote, Path local) {
        var t = System.nanoTime();
        try {
            var r = v.files().get(remote, local.toString(), null, true, Duration.ofMinutes(5));
            var secs = (System.nanoTime() - t) / 1e9;
            log.line(String.format("get %s: %s in %.1f s, %.2f MiB/s, sha %s", local.getFileName(), r.path("route").asText(r.toString()),
                    secs, Files.size(local) / 1048576.0 / secs, TrialLog.sha(local)));
        } catch (Exception e) {
            log.line("get " + local.getFileName() + " FAILED: " + e.getMessage());
        }
    }
}
