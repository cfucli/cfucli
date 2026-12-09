package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine.*;

/** Screen recording (PRP 001A): this machine's screen to an MP4, and with --far or --both the other side's too, which
 *  the other side allows on the same terms as running a command there and shows while it records. */
@Command(name = "record", description = "Record the screen to a video file: this machine's, the other side's (--far) or both (--both).")
public final class RecordCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", arity = "0..1", description = "start, stop, caption or status (default: ${DEFAULT-VALUE})")
    String action = "status";

    @Parameters(index = "1", arity = "0..1", description = "for caption: the words along the bottom of the video (empty removes them)")
    String text;

    @Option(names = "--far", description = "the other side of this session (it must let you run commands, and show a cfucli window)")
    boolean far;

    @Option(names = "--both", description = "this machine and the other side, one file each")
    boolean both;

    @Option(names = "--title", description = "a title card over the whole video for its first seconds (\\n starts a smaller line)")
    String title;

    @Option(names = "--caption", description = "words along the bottom from the start")
    String caption;

    @Option(names = "--fps", description = "frames a second, 1 to 30 (default 8)")
    Integer fps;

    @Option(names = "--folder", description = "where the file goes (default: Videos/cfucli in your home; Movies/cfucli on a Mac)")
    String folder;

    @Option(names = "--encoder", description = "auto (default), media-foundation, avfoundation, ffmpeg or mjpeg-avi")
    String encoder;

    @Option(names = "--whole-session", description = "stop by itself when the session on this node ends")
    boolean wholeSession;

    @Option(names = "--max-minutes", description = "stop by itself after this long (default 240)")
    Integer maxMinutes;

    @Override
    public Integer call() {
        if (!List.of("start", "stop", "caption", "status").contains(action)) {
            Out.err("cfucli: record start, stop, caption or status - not " + action);
            return Exits.USAGE;
        }
        var r = opts.client().call("record", args(), Duration.ofSeconds(150));
        if (opts.json) {
            Out.json(r);
            return failed(r) ? Exits.REFUSED : Exits.OK;
        }
        if (r.has("here")) say("This machine", r.path("here"));
        if (r.has("far")) say("The far side", r.path("far"));
        return failed(r) ? Exits.REFUSED : Exits.OK;
    }

    /** What the node's record verb is asked. */
    Map<String, Object> args() {
        var args = new LinkedHashMap<String, Object>(Map.of("action", action, "side", both ? "both" : far ? "far" : "here"));
        put(args, "title", title);
        put(args, "caption", action.equals("caption") ? Objects.toString(text, "") : caption);
        put(args, "encoder", encoder);
        put(args, "folder", folder == null ? null : Path.of(folder).toAbsolutePath().toString());
        if (fps != null) args.put("fps", fps);
        if (maxMinutes != null) args.put("maxMinutes", maxMinutes);
        if (wholeSession) args.put("wholeSession", true);
        return args;
    }

    /** A typed \n in a title or caption starts a new line, which no shell makes easy to type otherwise. */
    static void put(Map<String, Object> args, String key, String value) {
        if (value != null) args.put(key, value.replace("\\n", "\n"));
    }

    static boolean failed(JsonNode r) {
        return r.path("far").hasNonNull("error") || r.path("here").hasNonNull("error");
    }

    void say(String who, JsonNode n) {
        if (n.hasNonNull("error")) {
            Out.err(who + ": " + n.path("error").asText());
            return;
        }
        var file = n.path("file").asText("");
        switch (action) {
            case "start" -> Out.line(who + " records " + (file.isEmpty() ? "" : "to " + file)
                    + (n.has("encoder") ? " (" + n.path("encoder").asText() + ", " + n.path("width").asInt() + "x" + n.path("height").asInt()
                    + " at " + n.path("fps").asInt() + " fps)" : ""));
            case "stop" -> Out.line(n.has("bytes") ? who + " saved " + file + " - " + n.path("seconds").asDouble() + " s, " + n.path("frames").asLong()
                    + " frames, " + Out.bytes(n.path("bytes").asLong())
                    : n.has("last") ? who + " saved " + n.path("last").asText() : who + ": " + n.path("detail").asText("nothing was being recorded"));
            case "caption" -> Out.line(who + ": caption set");
            default -> Out.line(who + ": " + (n.path("recording").asBoolean() ? "recording to " + file + " for " + n.path("seconds").asDouble() + " s"
                    : "not recording") + (n.has("last") ? "; last: " + n.path("last").asText() : ""));
        }
        if (n.hasNonNull("notes")) Out.line("  " + n.path("notes").asText());
    }
}
