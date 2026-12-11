package cfucli.video;

import module java.base;

/** MP4/H.264 by an ffmpeg found on the PATH: raw BGRA frames into its stdin. Used only when the system encoder is not
 *  there; cfucli carries no ffmpeg of its own. */
final class FfmpegEncoder implements Encoder {

    final Process process;
    final OutputStream in;
    final Path file;
    final String codec;
    final Path video;
    final boolean audio;
    Narration narration;
    long narrationNanos;
    final Pace pace;
    final byte[] row;
    final StringBuilder errors = new StringBuilder();

    FfmpegEncoder(Process process, Path file, Path video, String codec, int width, int fps, boolean audio) {
        this.video = video;
        this.audio = audio;
        this.process = process;
        this.in = new BufferedOutputStream(process.getOutputStream(), 1 << 20);
        this.file = file;
        this.codec = codec;
        this.pace = new Pace(fps);
        this.row = new byte[width * 4];
        Thread.ofVirtual().name("ffmpeg stderr").start(() -> {
            try (var r = process.errorReader()) {
                r.lines().limit(40).forEach(l -> errors.append(l).append('\n'));
            } catch (IOException ignored) {
            }
        });
    }

    static Encoder open(Path file, int width, int height, int fps) {
        return open(file, width, height, fps, false);
    }

    static Encoder open(Path file, int width, int height, int fps, boolean audio) {
        var video = audio ? file.resolveSibling(file.getFileName() + ".silent.mp4") : file;
        var codec = codec().orElseThrow(() -> new IllegalStateException("no ffmpeg with an H.264 encoder on the PATH"));
        var cmd = List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgra",
                "-s", width + "x" + height, "-framerate", String.valueOf(fps), "-i", "-",
                "-c:v", codec, "-pix_fmt", "yuv420p", "-b:v", String.valueOf(Encoder.bitrate(width, height, fps)),
                "-movflags", "+faststart", video.toString());
        try {
            return new FfmpegEncoder(new ProcessBuilder(cmd).start(), file, video, codec, width, fps, audio);
        } catch (IOException e) {
            throw new IllegalStateException("cannot start ffmpeg: " + e.getMessage(), e);
        }
    }

    /** libx264 where the build has it, else the system encoder ffmpeg wraps. Empty when ffmpeg is not on the PATH. */
    static Optional<String> codec() {
        try {
            var p = new ProcessBuilder("ffmpeg", "-hide_banner", "-encoders").redirectErrorStream(true).start();
            var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(10, TimeUnit.SECONDS);
            return Stream.of("libx264", "h264_mf", "h264_videotoolbox", "libopenh264").filter(c -> text.contains(" " + c + " ")).findFirst();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    @Override
    public void frame(Shot shot, long nanos) {
        var copies = pace.copies(nanos);
        try {
            for (var c = 0; c < copies; c++) write(shot);
        } catch (IOException e) {
            throw new IllegalStateException("ffmpeg stopped taking frames: " + errors.toString().strip(), e);
        }
    }

    void write(Shot shot) throws IOException {
        var px = shot.pixels();
        var w = shot.width();
        for (var y = 0; y < shot.height(); y++) {
            for (var x = 0; x < w; x++) {
                var p = px[y * w + x];
                row[4 * x] = (byte) p;
                row[4 * x + 1] = (byte) (p >> 8);
                row[4 * x + 2] = (byte) (p >> 16);
                row[4 * x + 3] = (byte) 255;
            }
            in.write(row);
        }
    }

    @Override
    public void close() {
        try {
            in.close();
            if (!process.waitFor(60, TimeUnit.SECONDS)) process.destroyForcibly();
            if (process.exitValue() != 0) throw new IllegalStateException("ffmpeg failed: " + errors.toString().strip());
            if (audio) mux();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    @Override public boolean audio() { return audio; }

    @Override
    public void narrate(Narration narration, long nanos) {
        this.narration = narration;
        this.narrationNanos = nanos;
    }

    /** The silent video and the narration as a WAV beside it, into the final file: the video stream is copied, the voice becomes AAC. */
    void mux() throws IOException, InterruptedException {
        var wav = file.resolveSibling(file.getFileName() + ".narration.wav");
        try {
            var total = (int) Narration.samples(narrationNanos);
            Wav.write(wav, narration == null ? new short[total] : narration.render(0, total), Narration.RATE);
            var p = new ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", video.toString(), "-i", wav.toString(),
                    "-map", "0:v", "-map", "1:a", "-c:v", "copy", "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart", file.toString())
                    .redirectErrorStream(true).start();
            var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(120, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IllegalStateException("ffmpeg could not add the narration: " + text.strip());
        } finally {
            Files.deleteIfExists(wav);
            Files.deleteIfExists(video);
        }
    }

    @Override public String kind() { return "ffmpeg (" + codec + ")"; }
    @Override public Path file() { return file; }
}
