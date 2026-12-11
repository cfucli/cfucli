package cfucli.video;

import module java.base;

/** The narration of one recording: clips placed on the recording's own clock (paused time already left out), mixed
 *  into one mono 16-bit track at 48 kHz when the file is finished. */
public final class Narration {

    public static final int RATE = 48_000;

    record Clip(long start, short[] pcm) {}

    final List<Clip> clips = new ArrayList<>();

    synchronized void add(long atNanos, short[] pcm) {
        clips.add(new Clip(atNanos * RATE / 1_000_000_000L, pcm));
    }

    synchronized boolean empty() {
        return clips.isEmpty();
    }

    /** The mixed samples {@code from} .. {@code from + count} (silence where no clip plays; overlaps add, clipped). */
    synchronized short[] render(long from, int count) {
        var mix = new int[count];
        for (var clip : clips) {
            var lo = Math.max(from, clip.start());
            var hi = Math.min(from + count, clip.start() + clip.pcm().length);
            for (var s = lo; s < hi; s++) mix[(int) (s - from)] += clip.pcm()[(int) (s - clip.start())];
        }
        var out = new short[count];
        for (var i = 0; i < count; i++) out[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, mix[i]));
        return out;
    }

    static long samples(long nanos) {
        return nanos * RATE / 1_000_000_000L;
    }
}
