package cfucli.video;

import module java.base;

/** Reads a PCM WAV file (16-bit, mono or stereo, any rate) as mono 16-bit samples at {@link Narration#RATE}. */
final class Wav {

    static short[] read(Path file) {
        try {
            return parse(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN), file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static short[] parse(ByteBuffer b, Path file) {
        if (b.remaining() < 12 || b.getInt(0) != 0x46464952 || b.getInt(8) != 0x45564157) throw new IllegalArgumentException(file + " is not a WAV file");
        int channels = 0, rate = 0, bits = 0, format = 0;
        for (var at = 12; at + 8 <= b.limit(); ) {
            var id = b.getInt(at);
            var size = b.getInt(at + 4) & 0xFFFFFFFFL;
            var body = at + 8;
            if (id == 0x20746d66) {
                format = b.getShort(body) & 0xFFFF;
                channels = b.getShort(body + 2);
                rate = b.getInt(body + 4);
                bits = b.getShort(body + 14);
            } else if (id == 0x61746164) {
                if (format != 1 && format != 0xFFFE || bits != 16 || channels < 1 || channels > 2 || rate <= 0)
                    throw new IllegalArgumentException(file + " is not 16-bit PCM mono or stereo");
                var length = size == 0 || size == 0xFFFFFFFFL || body + size > b.limit() ? b.limit() - body : (int) size;
                return resample(b, body, length / (2 * channels), channels, rate);
            }
            at = (int) Math.min(b.limit(), body + size + (size & 1));
        }
        throw new IllegalArgumentException(file + " has no audio data");
    }

    static short[] resample(ByteBuffer b, int at, int frames, int channels, int rate) {
        var mono = new double[frames];
        for (var i = 0; i < frames; i++) {
            var sum = 0;
            for (var c = 0; c < channels; c++) sum += b.getShort(at + 2 * (i * channels + c));
            mono[i] = sum / (double) channels;
        }
        var n = (int) ((long) frames * Narration.RATE / rate);
        var out = new short[n];
        for (var i = 0; i < n; i++) {
            var pos = (double) i * rate / Narration.RATE;
            var j = (int) pos;
            var next = Math.min(j + 1, frames - 1);
            out[i] = (short) Math.round(mono[j] + (mono[next] - mono[j]) * (pos - j));
        }
        return out;
    }

    /** Writes mono 16-bit PCM as a WAV file. */
    static void write(Path file, short[] pcm, int rate) {
        var b = ByteBuffer.allocate(44 + pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36 + pcm.length * 2).putInt(0x45564157).putInt(0x20746d66).putInt(16)
         .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16)
         .putInt(0x61746164).putInt(pcm.length * 2);
        for (var s : pcm) b.putShort(s);
        try {
            Files.write(file, b.array());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Wav() {}
}
