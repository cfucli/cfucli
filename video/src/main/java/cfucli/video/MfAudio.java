package cfucli.video;

import module java.base;

import static cfucli.video.Com.*;
import static cfucli.video.Ffm.*;
import static cfucli.video.MfEncoder.*;
import static java.lang.foreign.ValueLayout.*;

/** The AAC track of an MP4 written through Media Foundation's sink writer: PCM in, the system's AAC encoder out. */
final class MfAudio {

    static final MemorySegment
        MEDIATYPE_AUDIO = guid("73647561-0000-0010-8000-00aa00389b71"),
        FORMAT_PCM = guid("00000001-0000-0010-8000-00aa00389b71"),
        FORMAT_AAC = guid("00001610-0000-0010-8000-00aa00389b71"),
        CHANNELS = guid("37e48bf5-645e-4c5b-89de-ada9e29b696a"),
        SAMPLE_RATE = guid("5faeeae7-0290-4c31-9e8a-c534f68d9dba"),
        BYTES_PER_SECOND = guid("1aab75c8-cfef-451c-ab95-ac034b8e1731"),
        BLOCK_ALIGN = guid("322de230-9eeb-43bd-ab7a-ff412251541d"),
        BITS = guid("f2deb57f-40fa-4764-aa33-ed4f2d1ff669"),
        AAC_PAYLOAD = guid("bfbabe79-7434-4d1c-94f0-72a7d7a5a2dc"),
        AAC_LEVEL = guid("7632f0e6-9538-4d61-acda-ea29c8c14456");
    static final int CHUNK = Narration.RATE;

    /** Adds the AAC stream (before BeginWriting) and returns its index. */
    static int add(MemorySegment writer, Arena arena) throws Throwable {
        var out = arena.allocate(P);
        var aac = type(out, FORMAT_AAC, 12_000);
        var pcm = type(out, FORMAT_PCM, Narration.RATE * 2);
        try {
            set(aac, AAC_PAYLOAD, 0);
            set(aac, AAC_LEVEL, 0x29);
            var index = arena.allocate(I);
            check((int) PPP_I.invokeExact(slot(writer, ADD_STREAM), writer, aac, index), "AddStream (no AAC encoder on this Windows?)");
            var s = index.get(I, 0);
            check((int) PIPP_I.invokeExact(slot(writer, SET_INPUT_TYPE), writer, s, pcm, NULL), "SetInputMediaType (audio)");
            return s;
        } finally {
            release(aac);
            release(pcm);
        }
    }

    static MemorySegment type(MemorySegment out, MemorySegment subtype, int bytesPerSecond) throws Throwable {
        check((int) MFCreateMediaType.invokeExact(out), "MFCreateMediaType");
        var t = out.get(P, 0);
        check((int) PPP_I.invokeExact(slot(t, SET_GUID), t, MT_MAJOR_TYPE, MEDIATYPE_AUDIO), "audio major type");
        check((int) PPP_I.invokeExact(slot(t, SET_GUID), t, MT_SUBTYPE, subtype), "audio subtype");
        set(t, BITS, 16);
        set(t, SAMPLE_RATE, Narration.RATE);
        set(t, CHANNELS, 1);
        set(t, BYTES_PER_SECOND, bytesPerSecond);
        if (subtype == FORMAT_PCM) set(t, BLOCK_ALIGN, 2);
        return t;
    }

    static void set(MemorySegment type, MemorySegment key, int value) throws Throwable {
        check((int) PPI_I.invokeExact(slot(type, SET_UINT32), type, key, value), "audio attribute");
    }

    /** Writes the whole track, {@code nanos} long, a second of samples at a time. */
    static void write(MemorySegment writer, int stream, Narration narration, long nanos, Arena arena) throws Throwable {
        var out = arena.allocate(P);
        var total = Narration.samples(nanos);
        for (var from = 0L; from < total; from += CHUNK) {
            var pcm = narration.render(from, (int) Math.min(CHUNK, total - from));
            var bytes = ByteBuffer.allocate(pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (var s : pcm) bytes.putShort(s);
            sample(writer, stream, bytes.array(), from * 10_000_000L / Narration.RATE, pcm.length * 10_000_000L / Narration.RATE, out);
        }
    }

    static void sample(MemorySegment writer, int stream, byte[] data, long time, long duration, MemorySegment out) throws Throwable {
        var buffer = NULL;
        var sample = NULL;
        try {
            check((int) MFCreateMemoryBuffer.invokeExact(data.length, out), "MFCreateMemoryBuffer (audio)");
            buffer = out.get(P, 0);
            check((int) PPPP_I.invokeExact(slot(buffer, LOCK), buffer, out, NULL, NULL), "Lock");
            MemorySegment.copy(data, 0, out.get(P, 0).reinterpret(data.length), JAVA_BYTE, 0, data.length);
            check((int) P_I.invokeExact(slot(buffer, UNLOCK), buffer), "Unlock");
            check((int) PI_I.invokeExact(slot(buffer, SET_LENGTH), buffer, data.length), "SetCurrentLength");
            check((int) MFCreateSample.invokeExact(out), "MFCreateSample");
            sample = out.get(P, 0);
            check((int) PP_I.invokeExact(slot(sample, ADD_BUFFER), sample, buffer), "AddBuffer");
            check((int) PL_I.invokeExact(slot(sample, SET_TIME), sample, time), "SetSampleTime");
            check((int) PL_I.invokeExact(slot(sample, SET_DURATION), sample, duration), "SetSampleDuration");
            check((int) PIP_I.invokeExact(slot(writer, WRITE), writer, stream, sample), "WriteSample (audio)");
        } finally {
            release(sample);
            release(buffer);
        }
    }

    private MfAudio() {}
}
