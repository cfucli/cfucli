package cfucli.node;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** Every file route between two in-process ends, against a local Worker (DEV_AUTH) and a stub Drive.
 *  Run with a scratch home: {@code java -Duser.home=<scratch> ... cfucli.node.RoutePairProbe <workerUrl> [bigMiB]}.
 *  Prints PASS/FAIL per scenario; with bigMiB, only sends that many MiB by wormhole. */
public final class RoutePairProbe {

    static final long MB = 1024 * 1024;
    static Path work;
    static int failed;

    public static void main(String[] a) throws Exception {
        work = Files.createDirectories(Path.of(System.getProperty("user.home"), "probe"));
        if (a.length > 1) { big(Long.parseLong(a[1])); return; }
        var drive = new StubDrive();
        System.setProperty("cfucli.drive.base", drive.base());
        connectDrive(a[0]);
        var ok = new Settings();
        var noWormhole = new Settings().wormholeMailboxUrl("ws://127.0.0.1:9/v1");
        var f1 = file("one.bin", MB);
        var f3 = file("three.bin", 3 * MB);
        var f6 = file("six.bin", 6 * MB);
        var f12 = file("twelve.bin", 12 * MB);
        var f30 = file("thirty.bin", 30 * MB);

        put("forced relay 1 MiB", ok, "relay", f1, "relay");
        put("forced relay 6 MiB is over the cap", ok, "relay", f6, "!over the relay's 5.0M cap");
        put("forced drive 12 MiB", ok, "drive", f12, "drive");
        check("drive file deleted after use, ciphertext only", drive.files.isEmpty()
              && drive.calls.stream().anyMatch(c -> c.startsWith("DELETE")));
        put("forced wormhole 12 MiB", ok, "wormhole", f12, "wormhole");
        put("auto 3 MiB, all routes up -> wormhole", ok, "auto", f3, "wormhole");
        put("auto 3 MiB, wormhole down -> drive", noWormhole, "auto", f3, "drive");
        drive.failing = true;
        put("auto 3 MiB, wormhole and drive down -> relay", noWormhole, "auto", f3, "relay");
        put("auto 30 MiB, wormhole and drive down, over cap -> refused", noWormhole, "auto", f30, "!could not be sent. Tried:");
        drive.failing = false;
        get("get auto 3 MiB (far end sends) -> wormhole", ok, f3, "wormhole");
        drive.stop();
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void big(long mib) throws Exception {
        var f = work.resolve("big.bin");
        if (!Files.exists(f) || Files.size(f) != mib * MB) gen(f, mib * MB);
        var started = System.nanoTime();
        put("forced wormhole " + mib + " MiB", new Settings(), "wormhole", f, "wormhole");
        System.out.printf("%d MiB in %.1f s%n", mib, (System.nanoTime() - started) / 1e9);
        System.exit(failed == 0 ? 0 : 1);
    }

    static void connectDrive(String worker) throws Exception {
        var http = HttpClient.newHttpClient();
        var signIn = new SignIn(worker);
        var nonce = signIn.start("probe@example.com", "probe").replaceAll(".*n=", "");
        http.send(HttpRequest.newBuilder(URI.create(worker + "/v1/auth/dev?n=" + nonce + "&email=probe@example.com")).build(),
                HttpResponse.BodyHandlers.ofString());
        // The sign-in and the Drive token live in the vault now: open one in this scratch home.
        if (!Secrets.unlocked()) Secrets.attach(Vault.exists() ? Vault.open("probe passphrase".toCharArray()) : Vault.create("probe passphrase".toCharArray()));
        AccountStore.save(signIn.await(Duration.ofSeconds(10)));
        var c = new DriveConnect(AccountStore.load().orElseThrow());
        var link = c.start();
        http.send(HttpRequest.newBuilder(URI.create(worker + "/v1/auth/dev?n=" + c.nonce)).build(), HttpResponse.BodyHandlers.ofString());
        c.await(Duration.ofSeconds(10));
        check("drive connect through the Worker (link " + link.replaceAll("\\?.*", "") + ")",
                DriveAuth.missing() == null && DriveAuth.accessToken().equals("dev-access"));
    }

    static void put(String what, Settings sender, String via, Path f, String expect) throws Exception {
        var ends = LoopEnd.pair(sender, new Settings());
        var dest = Files.createDirectories(work.resolve("in-" + System.nanoTime()));
        System.out.println("- " + what);
        JsonNode r;
        try {
            r = ends[0].mover.put(f.toString(), dest.toString(), via, false, Duration.ofMinutes(30));
        } catch (IllegalArgumentException e) {
            r = Wire.obj().put("ok", false).put("error", e.getMessage());
        }
        judge(what, r, expect, f, dest.resolve(f.getFileName()));
        ends[0].close();
        ends[1].close();
    }

    static void get(String what, Settings farEnd, Path f, String expect) throws Exception {
        var ends = LoopEnd.pair(new Settings(), farEnd);
        var dest = Files.createDirectories(work.resolve("in-" + System.nanoTime()));
        System.out.println("- " + what);
        var r = ends[0].mover.get(f.toString(), dest.toString(), "auto", false, Duration.ofMinutes(10));
        judge(what, r, expect, f, dest.resolve(f.getFileName()));
        ends[0].close();
        ends[1].close();
    }

    static void judge(String what, JsonNode r, String expect, Path src, Path dest) {
        System.out.println("  result " + r);
        if (expect.startsWith("!")) {
            check(what, !r.path("ok").asBoolean() && r.path("error").asText().contains(expect.substring(1)));
            return;
        }
        check(what, r.path("ok").asBoolean() && expect.equals(r.path("route").asText())
                    && FilePaths.sha256(src).equals(FilePaths.sha256(dest)));
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    static Path file(String name, long size) throws IOException {
        var f = work.resolve(name);
        gen(f, size);
        return f;
    }

    static void gen(Path f, long size) throws IOException {
        var rnd = new Random(size);
        var buf = new byte[1 << 20];
        try (var o = new BufferedOutputStream(Files.newOutputStream(f))) {
            for (var left = size; left > 0; left -= buf.length) {
                rnd.nextBytes(buf);
                o.write(buf, 0, (int) Math.min(buf.length, left));
            }
        }
    }

    private RoutePairProbe() {}
}
