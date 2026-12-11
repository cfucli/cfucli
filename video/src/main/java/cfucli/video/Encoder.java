package cfucli.video;

import module java.base;

/** Writes frames to one video file. Every call comes from the recorder's own thread. */
public interface Encoder extends AutoCloseable {

    /** {@code nanos} is the time of the frame since the recording started. */
    void frame(Shot shot, long nanos);

    /** Finishes the file so a player can open it. */
    @Override
    void close();

    /** What made the file, for the report: "media-foundation", "avfoundation", "ffmpeg (libx264)", "mjpeg-avi". */
    String kind();

    Path file();

    /** True when {@link #narrate} will be called before close: the file was opened with a narration track. */
    default boolean audio() {
        return false;
    }

    /** Writes the narration track, {@code nanos} long, once, after the last frame and before close. */
    default void narrate(Narration narration, long nanos) {
        throw new UnsupportedOperationException(kind() + " has no narration track");
    }

    /** The encoders this machine can try, best first: the system's own, then ffmpeg, then MJPEG in AVI, which always works. */
    static List<String> order(String wanted) {
        var os = System.getProperty("os.name", "").toLowerCase();
        var native_ = os.contains("win") ? "media-foundation" : os.contains("mac") ? "avfoundation" : null;
        if (wanted != null && !wanted.isBlank() && !"auto".equals(wanted)) return List.of(wanted);
        var all = new ArrayList<String>();
        if (native_ != null) all.add(native_);
        all.add("ffmpeg");
        all.add("mjpeg-avi");
        return all;
    }

    static String extension(String kind) {
        return "mjpeg-avi".equals(kind) ? ".avi" : ".mp4";
    }

    static Encoder open(String kind, Path file, int width, int height, int fps) {
        return open(kind, file, width, height, fps, false);
    }

    /** Whether this encoder can carry a narration track (AVFoundation and MJPEG cannot yet). */
    static boolean supportsAudio(String kind) {
        return "media-foundation".equals(kind) || "ffmpeg".equals(kind);
    }

    static Encoder open(String kind, Path file, int width, int height, int fps, boolean audio) {
        return switch (kind) {
            case "media-foundation" -> new MfEncoder(file, width, height, fps, audio);
            case "avfoundation" -> new AvfEncoder(file, width, height, fps);
            case "ffmpeg" -> FfmpegEncoder.open(file, width, height, fps, audio);
            case "mjpeg-avi" -> new MjpegAvi(file, width, height, fps);
            default -> throw new IllegalArgumentException("unknown encoder " + kind + " - one of media-foundation, avfoundation, ffmpeg, mjpeg-avi");
        };
    }

    /** Roughly what a screen at this size and rate needs to stay readable: text is sharp edges, which H.264 likes bits for. */
    static int bitrate(int width, int height, int fps) {
        return (int) Math.max(400_000, Math.min(8_000_000, (long) width * height * Math.max(fps, 5) / 10));
    }
}
