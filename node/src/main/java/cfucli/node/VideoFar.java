package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.FrameType;

/** Recording across the session. The viewer asks with a CONTROL frame carrying {"video": "start" | "stop" | "caption"};
 *  the host decides with the same rule as running a command there (not locked, not view only), and only records when
 *  somebody at the host can see that it does (a cfucli window there). The answer comes back in the host's STATE
 *  ("recording": the file) or as an ERROR frame with the reason. */
final class VideoFar {

    static final Duration ANSWER = Duration.ofSeconds(25);

    final NodeVideo video;
    final Set<String> watching = ConcurrentHashMap.newKeySet();

    VideoFar(NodeVideo video) {
        this.video = video;
    }

    /** The viewer's side. */
    ObjectNode ask(String action, JsonNode a) {
        var v = video.service.viewer;
        if (v == null) {
            if (video.service.host != null) return Wire.obj().put("error", "only the side that joined can ask the other side to record; record this machine with --here");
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
            case "start" -> {
                if (h.refuseIfRestricted("recording this screen")) return;
                if (!video.watched()) {
                    refuse(h, "this machine shows no cfucli window, so nobody there would see that its screen is recorded");
                    return;
                }
                var started = video.start(req, h.sessionId(), "the viewer");
                if (watching.add(h.sessionId())) h.onChange(() -> {
                    if (!h.connected()) Thread.ofVirtual().name("video stop").start(() -> {
                        try {
                            video.stop(h.sessionId());
                        } catch (RuntimeException ignored) {
                        }
                    });
                });
                h.echo("recording this screen to " + started.path("file").asText() + " - the viewer asked; it stops when they leave");
            }
            case "stop" -> {
                var done = video.stop(h.sessionId());
                if (done.hasNonNull("file")) h.echo("recording saved here: " + done.path("file").asText());
                h.announceState();
            }
            case "caption" -> {
                if (h.sessionId().equals(video.session)) video.words(req);
                else refuse(h, "the recording here was not started by this session");
            }
            default -> refuse(h, "unknown video request " + action);
        }
    }

    static void refuse(HostSession h, String why) {
        h.send(FrameType.ERROR, why.getBytes(StandardCharsets.UTF_8));
        h.note("refused remote recording: " + why);
    }
}
