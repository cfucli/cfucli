package cfucli.video;

import module java.base;

/** Synthetic frames for the encoder tests: a dark screen with a bright square that moves, so every frame differs. */
final class Frames {

    static Shot moving(Shot shot, int index) {
        var px = shot.pixels();
        Arrays.fill(px, 0xFF202838);
        var size = shot.height() / 4;
        var x0 = (index * 13) % (shot.width() - size);
        for (var y = size; y < 2 * size; y++)
            for (var x = x0; x < x0 + size; x++) px[y * shot.width() + x] = 0xFFFF7A45;
        return shot;
    }

    /** Writes {@code count} frames at {@code fps}, as the recorder would, and closes the file. */
    static Path write(Encoder encoder, int count, int fps) {
        var shot = Shot.blank(320, 240);
        for (var i = 0; i < count; i++) encoder.frame(moving(shot, i), i * 1_000_000_000L / fps);
        encoder.close();
        return encoder.file();
    }

    /** ffprobe's view of a file (codec, frames, duration), or empty when there is no ffprobe here. */
    static Optional<Map<String, String>> probe(Path file) {
        try {
            var p = new ProcessBuilder("ffprobe", "-v", "error", "-count_frames", "-select_streams", "v:0", "-show_entries",
                    "stream=codec_name,width,height,nb_read_frames:format=duration,format_name", "-of", "default=noprint_wrappers=1",
                    file.toString()).redirectErrorStream(true).start();
            var out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(60, TimeUnit.SECONDS);
            var map = new LinkedHashMap<String, String>();
            out.lines().filter(l -> l.contains("=")).forEach(l -> map.put(l.substring(0, l.indexOf('=')), l.substring(l.indexOf('=') + 1).strip()));
            return Optional.of(map);
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private Frames() {}
}
