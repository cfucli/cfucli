package cfucli.node;

import module java.base;
import cfucli.video.VideoResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The record verb's words on the wire: what the host's STATE says, and what the viewer makes of it. */
class NodeVideoTest {

    @Test
    void theHostsStateCarriesTheRecording() {
        var on = RemoteState.of(Wire.parse("{\"columns\":80,\"rows\":24,\"recording\":\"/v/cfucli-x-host.mp4\"}"));
        assertEquals("/v/cfucli-x-host.mp4", on.recording());
        var json = VideoFar.state(on);
        assertTrue(json.path("recording").asBoolean());
        assertEquals("/v/cfucli-x-host.mp4", json.path("file").asText());
        var off = RemoteState.of(Wire.parse("{\"recording\":null,\"recorded\":\"/v/a.mp4 (12 s, 96 frames, media-foundation)\"}"));
        assertNull(off.recording());
        assertFalse(VideoFar.state(off).path("recording").asBoolean());
        assertTrue(VideoFar.state(off).path("last").asText().contains("96 frames"));
    }

    @Test
    void anOlderHostSaysNothingAboutRecording() {
        var old = RemoteState.of(Wire.parse("{\"columns\":80,\"rows\":24,\"locked\":false}"));
        assertNull(old.recording());
        assertNull(old.recorded());
    }

    @Test
    void aFinishedRecordingIsDescribedWithItsSize() {
        var r = new VideoResult().file("/v/a.mp4").encoder("avfoundation").capture("coregraphics").width(1024).height(768).fps(8)
                .frames(96L).seconds(12.04).bytes(500_000L).startedAt("2026-12-09T12:00:00Z");
        var n = NodeVideo.describe(r);
        assertFalse(n.path("recording").asBoolean(), "a file with bytes is finished");
        assertEquals(12.0, n.path("seconds").asDouble());
        assertEquals(500_000, n.path("bytes").asLong());
        assertEquals("/v/a.mp4 (12 s, 96 frames, avfoundation)", NodeVideo.summary(r));
        assertTrue(NodeVideo.describe(new VideoResult().file("/v/b.mp4")).path("recording").asBoolean(), "no bytes yet: still recording");
    }
}
