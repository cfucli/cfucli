package cfucli.video;

import module java.base;

import static cfucli.video.Com.*;
import static cfucli.video.Ffm.*;
import static java.lang.foreign.ValueLayout.*;

/** MP4/H.264 through Windows Media Foundation's sink writer, frames handed in as NV12 so no converter has to be found.
 *  Built from the documented calls only (MFCreateSinkWriterFromURL, IMFSinkWriter, IMFSample, IMFMediaBuffer). */
final class MfEncoder implements Encoder {

    static final SymbolLookup OLE32 = lib("ole32"), MFPLAT = lib("mfplat"), MFREADWRITE = lib("mfreadwrite");
    static final MethodHandle
        CoInitializeEx = fn(OLE32, "CoInitializeEx", I, P, I),
        CoUninitialize = fn(OLE32, "CoUninitialize", null),
        MFStartup = fn(MFPLAT, "MFStartup", I, I, I),
        MFShutdown = fn(MFPLAT, "MFShutdown", I),
        MFCreateAttributes = fn(MFPLAT, "MFCreateAttributes", I, P, I),
        MFCreateMediaType = fn(MFPLAT, "MFCreateMediaType", I, P),
        MFCreateSample = fn(MFPLAT, "MFCreateSample", I, P),
        MFCreateMemoryBuffer = fn(MFPLAT, "MFCreateMemoryBuffer", I, I, P),
        MFCreateSinkWriterFromURL = fn(MFREADWRITE, "MFCreateSinkWriterFromURL", I, P, P, P, P);
    static final MemorySegment
        MT_MAJOR_TYPE = guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f"),
        MT_SUBTYPE = guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5"),
        MT_FRAME_SIZE = guid("1652c33d-d6b2-4012-b834-72030849a37d"),
        MT_FRAME_RATE = guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0"),
        MT_PIXEL_ASPECT_RATIO = guid("c6376a1e-8d0a-4027-be45-6d9a0ad39bb6"),
        MT_INTERLACE_MODE = guid("e2724bb8-e676-4806-b4b2-a8d6efb44ccd"),
        MT_AVG_BITRATE = guid("20332624-fb0d-4d9e-bd0d-cbf6786c102e"),
        MT_MPEG2_PROFILE = guid("ad76a80b-2d5c-4e0b-b375-64e520137036"),
        SINK_WRITER_DISABLE_THROTTLING = guid("08b845d8-2b74-4afe-9d53-be16d2d5ae4f"),
        MEDIATYPE_VIDEO = guid("73646976-0000-0010-8000-00aa00389b71"),
        FORMAT_H264 = fourcc("H264"),
        FORMAT_NV12 = fourcc("NV12");
    static final int MF_VERSION = 0x00020070, PROGRESSIVE = 2, H264_MAIN = 77,
        ADD_STREAM = 3, SET_INPUT_TYPE = 4, BEGIN = 5, WRITE = 6, FINALIZE = 11,
        SET_UINT32 = 21, SET_UINT64 = 22, SET_GUID = 24,
        SET_TIME = 36, SET_DURATION = 38, ADD_BUFFER = 42,
        LOCK = 3, UNLOCK = 4, SET_LENGTH = 6;

    final Arena arena = Arena.ofConfined();
    final Path file;
    final int width, height, fps, stream;
    final byte[] nv12;
    final MemorySegment out = arena.allocate(P);
    final boolean com, audio;
    int audioStream = -1;
    MemorySegment writer = NULL;
    long frames;

    MfEncoder(Path file, int width, int height, int fps) {
        this(file, width, height, fps, false);
    }

    MfEncoder(Path file, int width, int height, int fps, boolean audio) {
        this.audio = audio;
        this.file = file;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.nv12 = new byte[Nv12.size(width, height)];
        try {
            com = (int) CoInitializeEx.invokeExact(NULL, 0) >= 0;
            check((int) MFStartup.invokeExact(MF_VERSION, 0), "MFStartup");
            stream = open();
        } catch (Throwable t) {
            close();
            throw fail(t);
        }
    }

    int open() throws Throwable {
        var attrs = create(MFCreateAttributes, 2, "MFCreateAttributes");
        try {
            check((int) PPI_I.invokeExact(slot(attrs, SET_UINT32), attrs, SINK_WRITER_DISABLE_THROTTLING, 1), "throttling off");
            check((int) MFCreateSinkWriterFromURL.invokeExact(wide(arena, file.toString()), NULL, attrs, out), "MFCreateSinkWriterFromURL");
            writer = out.get(P, 0);
        } finally {
            release(attrs);
        }
        var output = type(FORMAT_H264);
        var input = type(FORMAT_NV12);
        try {
            check((int) PPI_I.invokeExact(slot(output, SET_UINT32), output, MT_AVG_BITRATE, Encoder.bitrate(width, height, fps)), "bitrate");
            check((int) PPI_I.invokeExact(slot(output, SET_UINT32), output, MT_MPEG2_PROFILE, H264_MAIN), "profile");
            var index = arena.allocate(I);
            check((int) PPP_I.invokeExact(slot(writer, ADD_STREAM), writer, output, index), "AddStream (no H.264 encoder on this Windows?)");
            var s = index.get(I, 0);
            if (audio) audioStream = MfAudio.add(writer, arena);
            check((int) PIPP_I.invokeExact(slot(writer, SET_INPUT_TYPE), writer, s, input, NULL), "SetInputMediaType");
            check((int) P_I.invokeExact(slot(writer, BEGIN), writer), "BeginWriting");
            return s;
        } finally {
            release(output);
            release(input);
        }
    }

    MemorySegment type(MemorySegment subtype) throws Throwable {
        var t = create(null, 0, "MFCreateMediaType");
        check((int) PPP_I.invokeExact(slot(t, SET_GUID), t, MT_MAJOR_TYPE, MEDIATYPE_VIDEO), "major type");
        check((int) PPP_I.invokeExact(slot(t, SET_GUID), t, MT_SUBTYPE, subtype), "subtype");
        check((int) PPI_I.invokeExact(slot(t, SET_UINT32), t, MT_INTERLACE_MODE, PROGRESSIVE), "interlace");
        check((int) PPL_I.invokeExact(slot(t, SET_UINT64), t, MT_FRAME_SIZE, (long) width << 32 | height), "frame size");
        check((int) PPL_I.invokeExact(slot(t, SET_UINT64), t, MT_FRAME_RATE, (long) fps << 32 | 1), "frame rate");
        check((int) PPL_I.invokeExact(slot(t, SET_UINT64), t, MT_PIXEL_ASPECT_RATIO, 1L << 32 | 1), "aspect ratio");
        return t;
    }

    MemorySegment create(MethodHandle attributes, int size, String step) throws Throwable {
        check(attributes == null ? (int) MFCreateMediaType.invokeExact(out) : (int) attributes.invokeExact(out, size), step);
        return out.get(P, 0);
    }

    @Override
    public void frame(Shot shot, long nanos) {
        Nv12.convert(shot, nv12);
        var buffer = NULL;
        var sample = NULL;
        try {
            check((int) MFCreateMemoryBuffer.invokeExact(nv12.length, out), "MFCreateMemoryBuffer");
            buffer = out.get(P, 0);
            check((int) PPPP_I.invokeExact(slot(buffer, LOCK), buffer, out, NULL, NULL), "Lock");
            MemorySegment.copy(nv12, 0, out.get(P, 0).reinterpret(nv12.length), JAVA_BYTE, 0, nv12.length);
            check((int) P_I.invokeExact(slot(buffer, UNLOCK), buffer), "Unlock");
            check((int) PI_I.invokeExact(slot(buffer, SET_LENGTH), buffer, nv12.length), "SetCurrentLength");
            check((int) MFCreateSample.invokeExact(out), "MFCreateSample");
            sample = out.get(P, 0);
            check((int) PP_I.invokeExact(slot(sample, ADD_BUFFER), sample, buffer), "AddBuffer");
            check((int) PL_I.invokeExact(slot(sample, SET_TIME), sample, nanos / 100), "SetSampleTime");
            check((int) PL_I.invokeExact(slot(sample, SET_DURATION), sample, 10_000_000L / fps), "SetSampleDuration");
            check((int) PIP_I.invokeExact(slot(writer, WRITE), writer, stream, sample), "WriteSample");
            frames++;
        } catch (Throwable t) {
            throw fail(t);
        } finally {
            release(sample);
            release(buffer);
        }
    }

    @Override public boolean audio() { return audio; }

    @Override
    public void narrate(Narration narration, long nanos) {
        try {
            MfAudio.write(writer, audioStream, narration, nanos, arena);
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    @Override
    public void close() {
        try {
            if (!writer.equals(NULL)) {
                var hr = frames == 0 ? 0 : (int) P_I.invokeExact(slot(writer, FINALIZE), writer);
                release(writer);
                writer = NULL;
                check(hr, "Finalize");
            }
        } catch (Throwable t) {
            throw fail(t);
        } finally {
            try {
                var ignored = (int) MFShutdown.invokeExact();
                if (com) CoUninitialize.invokeExact();
            } catch (Throwable ignored) {
            }
            arena.close();
        }
    }

    @Override public String kind() { return "media-foundation"; }
    @Override public Path file() { return file; }
}
