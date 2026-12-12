package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.FrameType;
import cfucli.relay.Ids;

/** Recording across the session. The viewer asks with a CONTROL frame carrying {"video": "start" | "stop" | "caption"};
 *  the host refuses with the same rule as running a command there (not locked, not view only), and otherwise asks the
 *  person at the host every time, yes or no, in a cfucli window there (audit M5, user: "Ask there every time"); with no
 *  window that can ask, it refuses. The answer comes back in the host's STATE ("recording": the file) or as an ERROR
 *  frame that says in plain words why not. A recording the far side asked for stops when that viewer leaves or the host
 *  locks the session. */
final class VideoFar {

    /** The viewer waits for the person at the host to answer, and a little more. */
    static final Duration ANSWER = Duration.ofSeconds(90);

    final NodeVideo video;
    final Set<String> watching = ConcurrentHashMap.newKeySet();
    final AtomicBoolean asking = new AtomicBoolean();

    VideoFar(NodeVideo video) {
        this.video = video;
    }

    /** The viewer's side. */
    ObjectNode ask(String action, JsonNode a) {
        var vs = video.service.pick(a, NodeService.Want.VIEWER);
        var v = vs == null ? null : vs.viewer;
        if (v == null) {
            if (video.service.host() != null) return Wire.obj().put("error", "only the side that joined can ask the other side to record; record this machine with --here");
            return Wire.obj().put("error", "no session on this node, so there is no far side to record");
        }
        if (action.equals("status")) return state(v.remote());
        var req = Wire.obj().put("video", action);
        for (var k : List.of("title", "caption", "fps", "titleSeconds")) if (a.hasNonNull(k)) req.set(k, a.get(k));
        var sentAt = System.currentTimeMillis();
        v.send(FrameType.CONTROL, Wire.line(req).getBytes(StandardCharsets.UTF_8));
        if (action.equals("caption")) return Wire.obj().put("sent", true);
        var before = v.remote().recording();
        var deadline = System.nanoTime() + ANSWER.toNanos();
        while (System.nanoTime() < deadline) {
            var refused = v.refusalSince(sentAt);
            if (refused != null) return Wire.obj().put("error", refused);
            var now = v.remote().recording();
            if (action.equals("start") && now != null) return state(v.remote());
            if (action.equals("stop") && now == null && (before != null || v.remote().recorded() != null)) return state(v.remote());
            HostSession.sleep(Duration.ofMillis(100));
        }
        return Wire.obj().put("error", "the far side did not answer in " + ANSWER.toSeconds() + " s (its cfucli may be too old to record)");
    }

    static ObjectNode state(RemoteState r) {
        var n = Wire.obj().put("recording", r.recording() != null);
        if (r.recording() != null) n.put("file", r.recording());
        if (r.recorded() != null) n.put("last", r.recorded());
        return n;
    }

    /** The host's side: a viewer asked. Runs on the session's reader, so the slow parts go to a thread of their own. */
    void handle(HostSession h, JsonNode req) {
        Thread.ofVirtual().name("video request").start(() -> {
            try {
                answer(h, Wire.str(req, "video", ""), req);
            } catch (RuntimeException e) {
                refuse(h, "could not do that: " + e.getMessage());
            }
        });
    }

    void answer(HostSession h, String action, JsonNode req) {
        switch (action) {
            case "start" -> start(h, req);
            case "stop" -> {
                var done = video.stop(h.sessionId());
                if (done.hasNonNull("file")) h.echo("recording saved here: " + done.path("file").asText());
                h.announceState();
            }
            case "caption" -> {
                if (h.sessionId().equals(video.session)) video.words(allowed(req));
                else refuse(h, "the recording here was not started by this session");
            }
            default -> refuse(h, "unknown video request " + action);
        }
    }

    void start(HostSession h, JsonNode req) {
        if (h.refuseIfRestricted("recording this screen")) return;
        if (video.recordingFor(h.sessionId())) {
            h.announceState();
            return;
        }
        if (!asking.compareAndSet(false, true)) {
            refuse(h, "the person there is already being asked about a recording");
            return;
        }
        RecordConsent said;
        try {
            said = askHere(h.sessionId());
        } finally {
            asking.set(false);
        }
        if (said != RecordConsent.YES) {
            refuse(h, said.told);
            return;
        }
        if (h.refuseIfRestricted("recording this screen")) return;
        var started = video.start(allowed(req), h.sessionId(), "the viewer");
        if (watching.add(h.sessionId())) h.onChange(() -> {
            if (!h.connected() || h.locked()) Thread.ofVirtual().name("video stop").start(() -> {
                try {
                    video.stop(h.sessionId());
                } catch (RuntimeException ignored) {
                }
            });
        });
        h.echo("recording this screen to " + started.path("file").asText() + " - the viewer asked and you said yes; it stops when they leave");
    }

    /** The window this node runs in asks; else the main window linked to it; else nobody can. */
    RecordConsent askHere(String sessionId) {
        var s = video.service;
        var who = "The person connected to session " + Ids.prettySessionId(sessionId);
        var detail = "wants to record your whole screen (every window on it, not only this shell) to a video file on this machine,"
                + " until they leave or you stop it (F7).";
        try {
            if (s.consent != ConsentGate.PASSWORD_IS_CONSENT) return s.consent.record(who, detail);
            var w = s.gate.linked();
            return w == null ? RecordConsent.NOBODY : w.record(who, detail);
        } catch (RuntimeException e) {
            return RecordConsent.NOBODY;
        }
    }

    /** What the far side may set: the words and the frame rate. Where the file goes, the encoder and how long it may run
     *  are this machine's own (audit M5). */
    static ObjectNode allowed(JsonNode req) {
        var n = Wire.obj();
        for (var k : List.of("title", "caption")) if (req.has(k)) n.set(k, req.get(k));
        if (req.hasNonNull("fps")) n.put("fps", Math.clamp(req.path("fps").asInt(8), 1, 15));
        if (req.hasNonNull("titleSeconds")) n.put("titleSeconds", Math.clamp(req.path("titleSeconds").asInt(5), 1, 30));
        return n;
    }

    static void refuse(HostSession h, String why) {
        h.send(FrameType.ERROR, why.getBytes(StandardCharsets.UTF_8));
        h.note("refused remote recording: " + why);
    }
}
