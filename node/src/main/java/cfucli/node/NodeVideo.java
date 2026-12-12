package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.video.*;

/** The record verb (PRP 001A): this machine's screen to a video file, and, through the session, the other side's.
 *  One recording per node. A recording asked for by the far end, or for a whole session, belongs to that session and
 *  stops when it ends; one started here runs until stopped here (or for four hours). */
final class NodeVideo {

    final NodeService service;
    final VideoFar far = new VideoFar(this);
    VideoRecorder recorder;
    /** The session the recording belongs to, or null when it was started here for its own sake. */
    String session;
    String by;
    VideoResult last;

    NodeVideo(NodeService service) {
        this.service = service;
    }

    JsonNode op(JsonNode a) {
        var action = Wire.str(a, "action", "status");
        var side = Wire.str(a, "side", "here");
        var out = Wire.obj();
        if (!side.equals("far")) out.set("here", here(action, a));
        if (!side.equals("here")) out.set("far", far.ask(action, a));
        return out;
    }

    JsonNode here(String action, JsonNode a) {
        return switch (action) {
            case "start" -> start(a, sessionHere(a), "this machine");
            case "stop" -> stop(null);
            case "caption" -> words(a);
            case "status" -> status();
            default -> throw new IllegalArgumentException("record: start, stop, caption or status, not " + action);
        };
    }

    /** --whole-session or --record on join/connect: this side now, the other side asked, both ending with the session. */
    JsonNode afterJoin(JsonNode a, JsonNode joined) {
        if (!Wire.bool(a, "record", false) || !(joined instanceof ObjectNode o)) return joined;
        var vs = service.slotOfViewer(joined.path("sessionId").asText(""));
        var v = vs == null ? null : vs.viewer;
        var req = Wire.obj().put("action", "start").put("title", Wire.str(a, "recordTitle", null));
        var rec = Wire.obj();
        try {
            rec.set("here", start(req, v == null ? null : v.sessionId(), "the session"));
        } catch (RuntimeException e) {
            rec.put("hereError", e.getMessage());
        }
        rec.set("far", far.ask("start", req));
        o.set("recording", rec);
        return o;
    }

    /** A recording started here for its own sake is not tied to a session, unless --whole-session says so. */
    String sessionHere(JsonNode a) {
        if (!Wire.bool(a, "wholeSession", false)) return null;
        var s = service.pick(a, NodeService.Want.ANY);
        return s == null ? null : s.id;
    }

    synchronized ObjectNode start(JsonNode a, String forSession, String asker) {
        if (recorder != null && recorder.running()) {
            if (Objects.equals(session, forSession)) return describe(recorder.status()).put("already", true);
            throw new IllegalStateException("this machine is already recording to " + recorder.status().file() + " (asked by " + by + ")");
        }
        var options = new VideoOptions().role(role()).title(Wire.str(a, "title", null)).caption(Wire.str(a, "caption", null))
                .encoder(Wire.str(a, "encoder", "auto")).folder(Wire.str(a, "folder", null));
        if (a.hasNonNull("fps")) options.fps(Wire.i(a, "fps", 8));
        if (a.hasNonNull("maxMinutes")) options.maxMinutes(Wire.i(a, "maxMinutes", 240));
        var r = VideoRecorder.start(options);
        recorder = r;
        session = forSession;
        by = asker;
        r.onFinish(done -> finished(r, done));
        System.err.println("[node] recording this screen to " + r.status().file() + " (" + r.status().encoder() + ", asked by " + asker + ")");
        announce();
        return describe(r.status()).put("watched", watched());
    }

    synchronized boolean recordingFor(String forSession) {
        return recorder != null && recorder.running() && forSession != null && forSession.equals(session);
    }

    synchronized ObjectNode stop(String onlyForSession) {
        var r = recorder;
        if (r == null || !r.running()) {
            if (onlyForSession != null) return Wire.obj().put("recording", false);
            return Wire.obj().put("recording", false).put("detail", "nothing is being recorded on this node");
        }
        if (onlyForSession != null && !onlyForSession.equals(session)) throw new IllegalStateException("the recording here was not started by this session");
        return describe(r.stop());
    }

    synchronized JsonNode words(JsonNode a) {
        var r = recorder;
        if (r == null || !r.running()) throw new IllegalStateException("nothing is being recorded on this node");
        if (a.has("title")) r.title(Wire.str(a, "title", null), Wire.boxedInt(a, "titleSeconds"));
        if (a.has("caption")) r.caption(Wire.str(a, "caption", null));
        return Wire.obj().put("caption", Wire.str(a, "caption", null)).put("title", Wire.str(a, "title", null));
    }

    synchronized void finished(VideoRecorder r, VideoResult done) {
        if (recorder == r) last = done;
        System.err.println("[node] recording saved: " + summary(done));
        announce();
    }

    /** Stops a recording that belonged to a session which is no longer here. */
    void sessionChanged() {
        String s;
        synchronized (this) {
            s = session;
        }
        if (s != null && !service.liveSessions().contains(s)) Thread.ofVirtual().name("video stop").start(() -> {
            try {
                stop(s);
            } catch (RuntimeException ignored) {
            }
        });
    }

    void announce() {
        for (var s : service.hostSlots()) s.host.announceState();
        service.sessionChanged();
    }

    /** Someone can see the indicator: the node runs inside a window, or a window is linked to it. */
    boolean watched() {
        return service.window != null || service.gate.linked() != null;
    }

    String role() {
        return service.host() != null ? "host" : service.viewer() != null ? "viewer" : "here";
    }

    synchronized ObjectNode status() {
        var n = Wire.obj();
        var r = recorder;
        n.put("recording", r != null && r.running());
        if (r != null && r.running()) describe(r.status()).properties().forEach(e -> n.set(e.getKey(), e.getValue()));
        if (last != null) n.put("last", summary(last));
        return n;
    }

    /** For the host's STATE: what the viewer's window shows about this machine. */
    synchronized ObjectNode state() {
        var r = recorder;
        var n = Wire.obj();
        if (r != null && r.running()) n.put("recording", r.status().file()); else n.putNull("recording");
        if (last != null) n.put("recorded", summary(last));
        return n;
    }

    static ObjectNode describe(VideoResult r) {
        var n = Wire.obj().put("recording", r.error() == null && r.bytes() == 0).put("file", r.file()).put("encoder", r.encoder())
                .put("capture", r.capture()).put("width", r.width()).put("height", r.height()).put("fps", r.fps())
                .put("frames", r.frames()).put("seconds", Math.round(r.seconds() * 10) / 10.0).put("startedAt", r.startedAt());
        if (r.bytes() > 0) n.put("bytes", r.bytes());
        if (r.notes() != null && !r.notes().isBlank()) n.put("notes", r.notes());
        if (r.error() != null) n.put("error", r.error());
        return n;
    }

    static String summary(VideoResult r) {
        return r.file() + " (" + Math.round(r.seconds()) + " s, " + r.frames() + " frames, " + r.encoder() + ")"
                + (r.error() == null ? "" : " - " + r.error());
    }
}
