package cfucli.video;

import module java.base;

import static cfucli.video.Ffm.*;
import static cfucli.video.Objc.*;
import static java.lang.foreign.ValueLayout.*;

/** MP4/H.264 through AVFoundation: an AVAssetWriter with one real-time video input, frames handed in as BGRA
 *  CVPixelBuffers through an AVAssetWriterInputPixelBufferAdaptor. macOS converts and encodes. */
final class AvfEncoder implements Encoder {

    static final SymbolLookup
        AVF = lib("/System/Library/Frameworks/AVFoundation.framework/AVFoundation"),
        CV = lib("/System/Library/Frameworks/CoreVideo.framework/CoreVideo");
    static final MethodHandle
        CVPixelBufferCreate = fn(CV, "CVPixelBufferCreate", I, P, L, L, I, P, P),
        CVPixelBufferLockBaseAddress = fn(CV, "CVPixelBufferLockBaseAddress", I, P, L),
        CVPixelBufferUnlockBaseAddress = fn(CV, "CVPixelBufferUnlockBaseAddress", I, P, L),
        CVPixelBufferGetBaseAddress = fn(CV, "CVPixelBufferGetBaseAddress", P, P),
        CVPixelBufferGetBytesPerRow = fn(CV, "CVPixelBufferGetBytesPerRow", L, P),
        CVPixelBufferRelease = fn(CV, "CVPixelBufferRelease", null, P);
    static final int BGRA = 0x42475241;
    static final long WRITING = 1, COMPLETED = 2;
    static final ValueLayout.OfInt LE = JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    final Arena arena = Arena.ofConfined();
    final Path file;
    final int width, height;
    final MemorySegment out = arena.allocate(P);
    MemorySegment writer = NULL, input = NULL, adaptor = NULL;
    long frames, dropped;

    AvfEncoder(Path file, int width, int height, int fps) {
        this.file = file;
        this.width = width;
        this.height = height;
        try {
            var pool = (MemorySegment) poolPush.invokeExact();
            try {
                open();
            } finally {
                poolPop.invokeExact(pool);
            }
        } catch (Throwable t) {
            release();
            arena.close();
            throw fail(t);
        }
    }

    void open() throws Throwable {
        var url = call(cls("NSURL"), "fileURLWithPath:", string(file.toString()));
        var err = arena.allocate(P);
        writer = (MemorySegment) sendPPP.invokeExact(call(cls("AVAssetWriter"), "alloc"), sel("initWithURL:fileType:error:"),
                url, constant(AVF, "AVFileTypeMPEG4"), err);
        if (writer.equals(NULL)) throw new IllegalStateException("AVAssetWriter: " + describe(err.get(P, 0)));
        var keys = arena.allocate(P, 3);
        var values = arena.allocate(P, 3);
        keys.setAtIndex(P, 0, constant(AVF, "AVVideoCodecKey"));
        values.setAtIndex(P, 0, constant(AVF, "AVVideoCodecTypeH264"));
        keys.setAtIndex(P, 1, constant(AVF, "AVVideoWidthKey"));
        values.setAtIndex(P, 1, number(width));
        keys.setAtIndex(P, 2, constant(AVF, "AVVideoHeightKey"));
        values.setAtIndex(P, 2, number(height));
        var settings = (MemorySegment) sendPPL.invokeExact(cls("NSDictionary"), sel("dictionaryWithObjects:forKeys:count:"), values, keys, 3L);
        input = call((MemorySegment) sendPP.invokeExact(cls("AVAssetWriterInput"), sel("assetWriterInputWithMediaType:outputSettings:"),
                constant(AVF, "AVMediaTypeVideo"), settings), "retain");
        voidBool.invokeExact(input, sel("setExpectsMediaDataInRealTime:"), (byte) 1);
        adaptor = call((MemorySegment) sendPP.invokeExact(cls("AVAssetWriterInputPixelBufferAdaptor"),
                sel("assetWriterInputPixelBufferAdaptorWithAssetWriterInput:sourcePixelBufferAttributes:"), input, NULL), "retain");
        if ((byte) sendBoolP.invokeExact(writer, sel("canAddInput:"), input) == 0) throw new IllegalStateException("AVAssetWriter refused the video input");
        voidP.invokeExact(writer, sel("addInput:"), input);
        if ((byte) sendBool.invokeExact(writer, sel("startWriting")) == 0) throw new IllegalStateException("startWriting: " + describe(call(writer, "error")));
        voidTime.invokeExact(writer, sel("startSessionAtSourceTime:"), time(arena, 0));
    }

    static String describe(MemorySegment error) throws Throwable {
        return error.equals(NULL) ? "unknown error" : text(call(error, "localizedDescription"));
    }

    @Override
    public void frame(Shot shot, long nanos) {
        try {
            var pool = (MemorySegment) poolPush.invokeExact();
            try {
                append(shot, nanos);
            } finally {
                poolPop.invokeExact(pool);
            }
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    void append(Shot shot, long nanos) throws Throwable {
        for (var i = 0; i < 100 && (byte) sendBool.invokeExact(input, sel("isReadyForMoreMediaData")) == 0; i++) Thread.sleep(5);
        if ((byte) sendBool.invokeExact(input, sel("isReadyForMoreMediaData")) == 0) {
            dropped++;
            return;
        }
        check((int) CVPixelBufferCreate.invokeExact(NULL, (long) width, (long) height, BGRA, NULL, out), "CVPixelBufferCreate");
        var buffer = out.get(P, 0);
        try {
            check((int) CVPixelBufferLockBaseAddress.invokeExact(buffer, 0L), "lock");
            var row = (long) CVPixelBufferGetBytesPerRow.invokeExact(buffer);
            var base = ((MemorySegment) CVPixelBufferGetBaseAddress.invokeExact(buffer)).reinterpret(row * height);
            for (var y = 0; y < height; y++) MemorySegment.copy(shot.pixels(), y * width, base, LE, y * row, width);
            check((int) CVPixelBufferUnlockBaseAddress.invokeExact(buffer, 0L), "unlock");
            try (var a = Arena.ofConfined()) {
                if ((byte) sendBoolPTime.invokeExact(adaptor, sel("appendPixelBuffer:withPresentationTime:"), buffer, time(a, nanos / 1000)) == 0)
                    throw new IllegalStateException("appendPixelBuffer: " + describe(call(writer, "error")));
            }
            frames++;
        } finally {
            CVPixelBufferRelease.invokeExact(buffer);
        }
    }

    static void check(int status, String step) {
        if (status != 0) throw new IllegalStateException(step + " failed: CoreVideo status " + status);
    }

    @Override
    public void close() {
        try {
            if (!writer.equals(NULL) && !input.equals(NULL)) {
                voidNone.invokeExact(input, sel("markAsFinished"));
                voidP.invokeExact(writer, sel("finishWritingWithCompletionHandler:"), NOOP_BLOCK);
                var until = System.nanoTime() + Duration.ofSeconds(60).toNanos();
                while ((long) sendLong.invokeExact(writer, sel("status")) == WRITING && System.nanoTime() < until) Thread.sleep(20);
                var status = (long) sendLong.invokeExact(writer, sel("status"));
                if (status != COMPLETED) throw new IllegalStateException("AVAssetWriter did not finish (status " + status + "): " + describe(call(writer, "error")));
            }
        } catch (Throwable t) {
            throw fail(t);
        } finally {
            release();
            arena.close();
        }
    }

    void release() {
        for (var o : List.of(adaptor, input, writer)) {
            try {
                if (!o.equals(NULL)) voidNone.invokeExact(o, sel("release"));
            } catch (Throwable ignored) {
            }
        }
        adaptor = input = writer = NULL;
    }

    @Override public String kind() { return "avfoundation"; }
    @Override public Path file() { return file; }
}
