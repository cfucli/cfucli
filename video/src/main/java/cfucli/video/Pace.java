package cfucli.video;

/** For containers with a fixed frame rate (raw video into ffmpeg, MJPEG in AVI): how many times to write the frame
 *  that arrived at {@code nanos}, so a slow capture repeats frames rather than making the video run fast. */
final class Pace {

    final int fps;
    long written;

    Pace(int fps) {
        this.fps = fps;
    }

    int copies(long nanos) {
        var due = nanos * fps / 1_000_000_000L + 1;
        var n = (int) Math.max(due - written, written == 0 ? 1 : 0);
        written += n;
        return n;
    }
}
