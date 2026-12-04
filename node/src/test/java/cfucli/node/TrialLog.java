package cfucli.node;

import module java.base;

/** A trial's record: each line stamped with the time and seconds since start, written through to
 *  a file at once so a window closed early still leaves everything so far. */
final class TrialLog {

    final Path file;
    final long started = System.nanoTime();

    TrialLog(Path file) {
        this.file = file;
    }

    synchronized void line(String text) {
        var l = String.format("%s +%6.1fs  %s", LocalTime.now().withNano(0), (System.nanoTime() - started) / 1e9, text);
        System.out.println(l);
        try {
            Files.writeString(file, l + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("cannot write " + file + ": " + e.getMessage());
        }
    }

    static String sha(Path p) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))).substring(0, 16);
    }

    static void sleep(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
