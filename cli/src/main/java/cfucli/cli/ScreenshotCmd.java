package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine.*;

/** A picture of the far machine's desktop, for looking at what a program there is showing: an agent debugging a window on
 *  another computer, say. Built from exec and get, so it works wherever those do. */
@Command(name = "screenshot", description = "Save a picture of the far machine's desktop here (a PNG).")
final class ScreenshotCmd implements Callable<Integer> {

    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "where to save it (default: screenshot-<time>.png here)")
    String out;

    @Override
    public Integer call() throws IOException {
        var node = opts.existing();
        var stamp = LocalDateTime.now().format(STAMP);
        var probe = run(node, ScreenshotPlan.PROBE);
        var os = ScreenshotPlan.os(probe.path("exitCode").asInt(1), probe.path("stdout").asText(""));
        var made = run(node, ScreenshotPlan.capture(os, stamp));
        var remote = made.path("stdout").asText("").lines().map(String::strip).filter(l -> !l.isBlank()).reduce((a, b) -> b).orElse("");
        if (made.path("exitCode").asInt(1) != 0 || remote.isBlank()) {
            Out.err("cfucli: the far machine could not take a picture: " + made.path("stderr").asText("").strip());
            return Exits.REFUSED;
        }
        var local = Path.of(out != null ? out : "screenshot-" + stamp + ".png").toAbsolutePath().normalize();
        var got = node.call("get", Map.of("remote", remote, "local", local.toString(), "via", "auto", "force", true,
                "waitMs", Duration.ofSeconds(120).toMillis()), Duration.ofSeconds(150));
        run(node, ScreenshotPlan.remove(os, remote));
        if (!got.path("ok").asBoolean()) {
            Out.err("cfucli: screenshot - " + got.path("error").asText("it did not arrive"));
            return Exits.REFUSED;
        }
        Out.line(local + "   " + Out.bytes(Files.size(local)));
        if (ScreenshotPlan.oneColour(local)) {
            Out.err("cfucli: the picture is one flat colour. On a Mac the program that runs the session needs Screen Recording"
                    + " permission (System Settings, Privacy and Security); a locked or sleeping screen also gives this.");
        }
        return Exits.OK;
    }

    static JsonNode run(cfucli.node.NodeClient node, String command) {
        return node.call("exec", Map.of("command", command, "timeoutMs", 60_000L, "detach", false), Duration.ofSeconds(90));
    }
}
