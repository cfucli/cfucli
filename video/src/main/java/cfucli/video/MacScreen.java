package cfucli.video;

import module java.base;

import static cfucli.video.Ffm.*;
import static java.lang.foreign.ValueLayout.*;

/** The main display of macOS through CoreGraphics: CGDisplayCreateImage per frame, read as BGRA. The system leaves
 *  the pointer out, so it is drawn where CGEvent says it is. Needs Screen Recording permission for the program that
 *  started cfucli; without it macOS hands back the desktop with no windows on it. */
final class MacScreen implements Screen {

    static final SymbolLookup
        CG = lib("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics"),
        CF = lib("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation");
    static final StructLayout
        POINT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"), JAVA_DOUBLE.withName("y")),
        RECT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"), JAVA_DOUBLE.withName("y"), JAVA_DOUBLE.withName("w"), JAVA_DOUBLE.withName("h"));
    static final MethodHandle
        CGMainDisplayID = fn(CG, "CGMainDisplayID", I),
        CGDisplayCreateImage = fn(CG, "CGDisplayCreateImage", P, I),
        CGDisplayBounds = fn(CG, "CGDisplayBounds", RECT, I),
        CGImageGetWidth = fn(CG, "CGImageGetWidth", L, P),
        CGImageGetHeight = fn(CG, "CGImageGetHeight", L, P),
        CGImageGetBytesPerRow = fn(CG, "CGImageGetBytesPerRow", L, P),
        CGImageGetBitsPerPixel = fn(CG, "CGImageGetBitsPerPixel", L, P),
        CGImageGetBitmapInfo = fn(CG, "CGImageGetBitmapInfo", I, P),
        CGImageGetDataProvider = fn(CG, "CGImageGetDataProvider", P, P),
        CGDataProviderCopyData = fn(CG, "CGDataProviderCopyData", P, P),
        CGImageRelease = fn(CG, "CGImageRelease", null, P),
        CGEventCreate = fn(CG, "CGEventCreate", P, P),
        CGEventGetLocation = fn(CG, "CGEventGetLocation", POINT, P),
        CFDataGetBytePtr = fn(CF, "CFDataGetBytePtr", P, P),
        CFRelease = fn(CF, "CFRelease", null, P);
    static final int BYTE_ORDER_MASK = 0x7000, LITTLE_32 = 0x2000;

    final Arena arena = Arena.ofConfined();
    final SegmentAllocator scratch = SegmentAllocator.prefixAllocator(arena.allocate(64));
    final int display, width, height;
    final double pointsWide;

    MacScreen() {
        try {
            display = (int) CGMainDisplayID.invokeExact();
            var bounds = (MemorySegment) CGDisplayBounds.invokeExact((SegmentAllocator) arena, display);
            pointsWide = bounds.get(JAVA_DOUBLE, 16);
            var img = (MemorySegment) CGDisplayCreateImage.invokeExact(display);
            if (img.equals(NULL)) throw new IllegalStateException("CGDisplayCreateImage gave nothing (no Screen Recording permission?)");
            width = Shot.even((int) (long) CGImageGetWidth.invokeExact(img));
            height = Shot.even((int) (long) CGImageGetHeight.invokeExact(img));
            CGImageRelease.invokeExact(img);
        } catch (Throwable t) {
            arena.close();
            throw fail(t);
        }
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public String kind() { return "coregraphics"; }

    @Override
    public void grab(Shot into) {
        try {
            var img = (MemorySegment) CGDisplayCreateImage.invokeExact(display);
            if (img.equals(NULL)) throw new IllegalStateException("CGDisplayCreateImage gave nothing");
            try {
                copy(img, into);
            } finally {
                CGImageRelease.invokeExact(img);
            }
            pointer(into);
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    void copy(MemorySegment img, Shot into) throws Throwable {
        if ((long) CGImageGetBitsPerPixel.invokeExact(img) != 32) throw new IllegalStateException("not a 32-bit screen image");
        var rowBytes = (long) CGImageGetBytesPerRow.invokeExact(img);
        var little = ((int) CGImageGetBitmapInfo.invokeExact(img) & BYTE_ORDER_MASK) == LITTLE_32;
        var provider = (MemorySegment) CGImageGetDataProvider.invokeExact(img);
        var data = (MemorySegment) CGDataProviderCopyData.invokeExact(provider);
        try {
            var base = ((MemorySegment) CFDataGetBytePtr.invokeExact(data)).reinterpret(rowBytes * height);
            var layout = little ? JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN) : JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
            var px = into.pixels();
            for (var y = 0; y < height; y++) MemorySegment.copy(base, layout, y * rowBytes, px, y * width, width);
        } finally {
            CFRelease.invokeExact(data);
        }
    }

    void pointer(Shot into) throws Throwable {
        var event = (MemorySegment) CGEventCreate.invokeExact(NULL);
        if (event.equals(NULL)) return;
        try {
            var at = (MemorySegment) CGEventGetLocation.invokeExact(scratch, event);
            var scale = pointsWide > 0 ? width / pointsWide : 1;
            Pixels.pointer(into, (int) (at.get(JAVA_DOUBLE, 0) * scale), (int) (at.get(JAVA_DOUBLE, 8) * scale), Math.max(1, (int) Math.round(scale)));
        } finally {
            CFRelease.invokeExact(event);
        }
    }

    @Override
    public void close() {
        arena.close();
    }
}
