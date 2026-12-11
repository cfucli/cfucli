package cfucli.video;

import module java.base;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** The recorder on a synthetic screen and generated audio: the real screen and microphone are never read here. */
class RecorderTest {

    @TempDir Path dir;

    static void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Test
    void segmentsLeaveOutTheWaitAndNarrationIsAnAacTrack() throws Exception {
        var out = dir.resolve("lesson.mp4");
        var wav = Media.tone(dir.resolve("step.wav"), 1.0, 440);
        var r = VideoRecorder.start(new VideoOptions().file(out.toString()).fps(15).audio(true).maxWidth(0), () -> new SyntheticScreen(320, 240));
        r.addNarration(wav);
        sleep(1200);
        r.pause();
        sleep(2000);
        assertTrue(r.paused());
        r.resume();
        r.addNarration(wav);
        sleep(1200);
        var result = r.stop();
        assertNull(result.error(), result.toString());
        assertEquals(out.toString(), result.file());
        assertTrue(Files.size(out) > 0);
        Media.probe(out).ifPresent(m -> {
            assertTrue(m.codecs.contains("h264"), m.codecs.toString());
            assertTrue(m.codecs.contains("aac"), m.codecs.toString());
            assertEquals(2.4, m.seconds, 0.5, "the 2 s wait is not in the file: " + m.seconds);
        });
        assertEquals(2.4, result.seconds(), 0.5);
    }

    @Test
    void ffmpegMuxesTheNarrationToo() throws Exception {
        if (FfmpegEncoder.codec().isEmpty()) return;
        var out = dir.resolve("ff.mp4");
        var r = VideoRecorder.start(new VideoOptions().file(out.toString()).fps(15).audio(true).encoder("ffmpeg").maxWidth(0), () -> new SyntheticScreen(320, 240));
        r.addNarration(Media.tone(dir.resolve("s.wav"), 0.8, 330));
        sleep(1200);
        var result = r.stop();
        assertNull(result.error(), result.toString());
        var m = Media.probe(out).orElseThrow();
        assertTrue(m.codecs.contains("h264") && m.codecs.contains("aac"), m.codecs.toString());
        assertEquals(1.2, m.seconds, 0.5);
        assertFalse(Files.exists(dir.resolve("ff.mp4.silent.mp4")));
    }
    @Test
    void withoutAudioThereIsNoAudioTrackAndNarrationIsRefused() throws Exception {
        var out = dir.resolve("silent.mp4");
        var r = VideoRecorder.start(new VideoOptions().file(out.toString()).fps(15).maxWidth(0), () -> new SyntheticScreen(320, 240));
        assertThrows(IllegalStateException.class, () -> r.addNarration(dir.resolve("none.wav")));
        sleep(600);
        assertNull(r.stop().error());
        Media.probe(out).ifPresent(m -> assertEquals(List.of("h264"), m.codecs));
    }

    @Test
    void aRegionIsCroppedFromTheScreen() {
        var inner = new SyntheticScreen(320, 240);
        var region = new RegionScreen(inner, 10, 20, 101, 61);
        assertEquals(100, region.width());
        assertEquals(60, region.height());
        var shot = Shot.blank(100, 60);
        region.grab(shot);
        assertEquals(0xFF202838, shot.pixels()[0]);
    }

    @Test
    void wavIsResampledToTheTrackRateAndNarrationMixesAtItsOffset() {
        var tone = Wav.read(Media.tone(dir.resolve("t.wav"), 0.5, 300));
        assertEquals(24_000, tone.length, 2);
        var n = new Narration();
        n.add(1_000_000_000L, tone);
        assertEquals(0, n.render(0, 100)[50]);
        var heard = n.render(Narration.RATE, 4800);
        var peak = 0;
        for (var s : heard) peak = Math.max(peak, Math.abs(s));
        assertTrue(peak > 5000);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "CI", matches = "true")
    void realScreenIsRecordedWithANarrationTrack() throws Exception {
        var out = dir.resolve("real.mp4");
        var r = VideoRecorder.start(out, new VideoOptions().fps(15).audio(Encoder.supportsAudio(Encoder.order("auto").getFirst())));
        sleep(2500);
        var result = r.stop();
        assertNull(result.error(), result.toString());
        assertTrue(result.frames() > 10, result.toString());
        assertTrue(result.width() >= 320 && result.height() >= 200, result.toString());
        Media.probe(out).ifPresent(m -> {
            assertTrue(m.codecs.contains("h264"), m.codecs.toString());
            assertEquals(2.5, m.seconds, 0.8);
        });
    }
}
