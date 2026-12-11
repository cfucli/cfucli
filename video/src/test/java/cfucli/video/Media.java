package cfucli.video;

import module java.base;

/** ffprobe's list of streams and the file's duration, for the recorder tests. */
final class Media {

    final List<String> codecs = new ArrayList<>();
    double seconds;

    static Optional<Media> probe(Path file) {
        try {
            var p = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "stream=codec_name,codec_type:format=duration",
                    "-of", "default=noprint_wrappers=1", file.toString()).redirectErrorStream(true).start();
            var out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(60, TimeUnit.SECONDS);
            var m = new Media();
            out.lines().forEach(l -> {
                if (l.startsWith("codec_name=")) m.codecs.add(l.substring(11).strip());
                if (l.startsWith("duration=")) m.seconds = Double.parseDouble(l.substring(9).strip());
            });
            return Optional.of(m);
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    /** One second-long mono tone as a 24 kHz WAV, the shape a speech service delivers. */
    static Path tone(Path file, double seconds, double hz) {
        var rate = 24_000;
        var pcm = new short[(int) (seconds * rate)];
        for (var i = 0; i < pcm.length; i++) pcm[i] = (short) (12_000 * Math.sin(2 * Math.PI * hz * i / rate));
        Wav.write(file, pcm, rate);
        return file;
    }

    private Media() {}
}
