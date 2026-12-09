package cfucli.video;

import module java.base;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Each encoder writes three seconds of synthetic frames; the file must be what a player expects. ffprobe, when it is
 *  on the PATH, reads it back: codec, size, frame count and duration. */
class EncodersTest {

    @TempDir Path dir;

    @Test
    void mjpegInAviHasEveryFrameAndAnIndex() throws Exception {
        var file = Frames.write(new MjpegAvi(dir.resolve("a.avi"), 320, 240, 8), 24, 8);
        var bytes = Files.readAllBytes(file);
        assertEquals("RIFF", new String(bytes, 0, 4, StandardCharsets.US_ASCII));
        assertEquals("AVI ", new String(bytes, 8, 4, StandardCharsets.US_ASCII));
        assertEquals(bytes.length - 8, ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt());
        assertEquals(24, ByteBuffer.wrap(bytes, 48, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(), "total frames in avih");
        assertTrue(new String(bytes, StandardCharsets.ISO_8859_1).contains("idx1"));
        Frames.probe(file).ifPresent(p -> {
            assertEquals("mjpeg", p.get("codec_name"), p.toString());
            assertEquals("24", p.get("nb_read_frames"), p.toString());
            assertEquals(3.0, Double.parseDouble(p.get("duration")), 0.2, p.toString());
        });
    }

    @Test
    void aSlowCaptureRepeatsFramesSoTheVideoKeepsRealTime() throws Exception {
        var avi = new MjpegAvi(dir.resolve("slow.avi"), 320, 240, 8);
        var shot = Shot.blank(320, 240);
        for (var i = 0; i < 6; i++) avi.frame(Frames.moving(shot, i), i * 500_000_000L);
        avi.close();
        assertEquals(21, ByteBuffer.wrap(Files.readAllBytes(avi.file()), 48, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(),
                "six frames half a second apart fill 2.5 s at 8 fps");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void mediaFoundationWritesH264InMp4() {
        var file = Frames.write(new MfEncoder(dir.resolve("mf.mp4"), 320, 240, 8), 24, 8);
        assertMp4(file);
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void avFoundationWritesH264InMp4() {
        var file = Frames.write(new AvfEncoder(dir.resolve("avf.mp4"), 320, 240, 8), 24, 8);
        assertMp4(file);
    }

    @Test
    void ffmpegWritesH264WhenItIsThere() {
        if (FfmpegEncoder.codec().isEmpty()) return;
        assertMp4(Frames.write(FfmpegEncoder.open(dir.resolve("ff.mp4"), 320, 240, 8), 24, 8));
    }

    static void assertMp4(Path file) {
        try {
            var head = Arrays.copyOf(Files.readAllBytes(file), 12);
            assertEquals("ftyp", new String(head, 4, 4, StandardCharsets.US_ASCII), "an MP4 starts with ftyp");
        } catch (IOException e) {
            fail(e);
        }
        Frames.probe(file).ifPresent(p -> {
            assertEquals("h264", p.get("codec_name"), p.toString());
            assertEquals("320", p.get("width"));
            assertEquals("240", p.get("height"));
            assertEquals(24, Integer.parseInt(p.get("nb_read_frames")), 2, p.toString());
            assertEquals(3.0, Double.parseDouble(p.get("duration")), 0.3, p.toString());
        });
    }
}
