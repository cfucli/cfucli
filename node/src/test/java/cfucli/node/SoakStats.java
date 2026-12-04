package cfucli.node;

import module java.base;

/** What the soak counts: every line of every command (lost, duplicated, out of order), commands
 *  that failed, files that arrived different, and how long the session took to answer again after
 *  each fault. */
final class SoakStats {

    static final int LINES = 100;

    final AtomicLong commands = new AtomicLong(), lines = new AtomicLong(), lost = new AtomicLong(),
            duplicated = new AtomicLong(), disordered = new AtomicLong(), failedCommands = new AtomicLong(),
            files = new AtomicLong(), badFiles = new AtomicLong(), faults = new AtomicLong();
    final List<Long> recoveryMs = new CopyOnWriteArrayList<>();
    final List<Long> latencyMs = new CopyOnWriteArrayList<>();
    volatile long faultEndedAt;
    volatile String lastFault = "";

    void faultEnded(String what) {
        faults.incrementAndGet();
        lastFault = what;
        faultEndedAt = System.nanoTime();
    }

    void counted(ViewerSession v) {
        var started = System.nanoTime();
        var r = v.exec("powershell -NoProfile -c \"1.." + LINES + " | % { $_; Start-Sleep -Milliseconds 10 }\"", null,
                Duration.ofSeconds(120), null);
        commands.incrementAndGet();
        var got = r.stdout() == null ? List.<String>of() : r.stdout().lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        var seen = new HashSet<String>();
        var prev = 0;
        for (var s : got) {
            if (!seen.add(s)) duplicated.incrementAndGet();
            var n = parse(s);
            if (n < prev) disordered.incrementAndGet();
            prev = Math.max(prev, n);
        }
        lines.addAndGet(got.size());
        var missing = IntStream.rangeClosed(1, LINES).filter(i -> !seen.contains(Integer.toString(i))).count();
        lost.addAndGet(missing);
        if (r.exitCode() == null || r.exitCode() != 0 || missing > 0) failedCommands.incrementAndGet();
        else after(started);
    }

    /** The first good command that started after a fault ended closes its recovery time. */
    void after(long started) {
        var f = faultEndedAt;
        if (f != 0 && started >= f) {
            recoveryMs.add((System.nanoTime() - f) / 1_000_000);
            faultEndedAt = 0;
        }
        latencyMs.add((System.nanoTime() - started) / 1_000_000);
    }

    void file(ViewerSession v) {
        try {
            var home = Path.of(System.getProperty("user.home"));
            var src = home.resolve("soak-1m.bin");
            if (!Files.exists(src)) {
                var b = new byte[1 << 20];
                new Random(1).nextBytes(b);
                Files.write(src, b);
            }
            var dest = home.resolve("soak-got-" + files.incrementAndGet() + ".bin");
            var r = v.files().put(src.toString(), dest.toString(), FileRoute.RELAY, true, Duration.ofMinutes(5));
            if (!Files.exists(dest) || Files.mismatch(src, dest) != -1) bad("file " + files + ": " + r);
            Files.deleteIfExists(dest);
        } catch (Exception e) {
            bad("file " + files + ": " + e);
        }
    }

    volatile String lastBad = "";

    void bad(String why) {
        badFiles.incrementAndGet();
        lastBad = why;
        System.out.println("BAD " + why);
    }

    static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    String line() {
        return "commands " + commands + " lines " + lines + " lost " + lost + " duplicated " + duplicated
                + " disordered " + disordered + " failedCommands " + failedCommands + " files " + files
                + " badFiles " + badFiles + " faults " + faults + " recoveries " + recoveryMs.size();
    }

    String summary() {
        return line() + " recoveryMs " + stats(recoveryMs) + " commandMs " + stats(latencyMs);
    }

    static String stats(List<Long> xs) {
        if (xs.isEmpty()) return "-";
        var s = xs.stream().sorted().toList();
        return "median " + s.get(s.size() / 2) + " p95 " + s.get(Math.min(s.size() - 1, s.size() * 95 / 100)) + " max " + s.getLast();
    }
}
