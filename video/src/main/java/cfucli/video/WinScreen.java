package cfucli.video;

import module java.base;

import static cfucli.video.Ffm.*;
import static java.lang.foreign.ValueLayout.*;

/** The primary screen of Windows through GDI: one BitBlt into a top-down 32-bit DIB per frame, the pointer drawn
 *  on with DrawIconEx, all in physical pixels (the thread is made per-monitor DPI aware, or a scaled screen would
 *  come back cut short). */
final class WinScreen implements Screen {

    static final SymbolLookup USER32 = lib("user32"), GDI32 = lib("gdi32");
    static final MethodHandle
        GetDC = fn(USER32, "GetDC", P, P),
        ReleaseDC = fn(USER32, "ReleaseDC", I, P, P),
        GetSystemMetrics = fn(USER32, "GetSystemMetrics", I, I),
        GetCursorInfo = fn(USER32, "GetCursorInfo", I, P),
        GetIconInfo = fn(USER32, "GetIconInfo", I, P, P),
        DrawIconEx = fn(USER32, "DrawIconEx", I, P, I, I, P, I, I, I, P, I),
        CreateCompatibleDC = fn(GDI32, "CreateCompatibleDC", P, P),
        CreateDIBSection = fn(GDI32, "CreateDIBSection", P, P, P, I, P, P, I),
        SelectObject = fn(GDI32, "SelectObject", P, P, P),
        BitBlt = fn(GDI32, "BitBlt", I, P, I, I, I, I, P, I, I, I),
        DeleteObject = fn(GDI32, "DeleteObject", I, P),
        DeleteDC = fn(GDI32, "DeleteDC", I, P);
    static final int SRCCOPY = 0x00CC0020, CAPTUREBLT = 0x40000000, DI_NORMAL = 3, CURSOR_SHOWING = 1;
    static final long DPI_PER_MONITOR_V2 = -4;

    final Arena arena = Arena.ofConfined();
    final int screenW, screenH, width, height;
    final MemorySegment screenDc, memDc, bitmap, old, bits, cursor, icon;

    WinScreen() {
        try {
            perMonitorDpi();
            screenW = (int) GetSystemMetrics.invokeExact(0);
            screenH = (int) GetSystemMetrics.invokeExact(1);
            width = Shot.even(screenW);
            height = Shot.even(screenH);
            screenDc = (MemorySegment) GetDC.invokeExact(NULL);
            memDc = (MemorySegment) CreateCompatibleDC.invokeExact(screenDc);
            var info = arena.allocate(44);
            info.set(I, 0, 40);
            info.set(I, 4, width);
            info.set(I, 8, -height);
            info.set(JAVA_SHORT, 12, (short) 1);
            info.set(JAVA_SHORT, 14, (short) 32);
            var out = arena.allocate(P);
            bitmap = (MemorySegment) CreateDIBSection.invokeExact(memDc, info, 0, out, NULL, 0);
            if (bitmap.equals(NULL)) throw new IllegalStateException("CreateDIBSection failed for " + width + "x" + height);
            bits = out.get(P, 0).reinterpret((long) width * height * 4);
            old = (MemorySegment) SelectObject.invokeExact(memDc, bitmap);
            cursor = arena.allocate(24);
            icon = arena.allocate(32);
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    /** Per thread, so nothing else in the process changes; absent before Windows 10 1607, where it simply is not done. */
    static void perMonitorDpi() {
        try {
            var set = fn(USER32, "SetThreadDpiAwarenessContext", P, P);
            var ignored = (MemorySegment) set.invokeExact(MemorySegment.ofAddress(DPI_PER_MONITOR_V2));
        } catch (Throwable ignored) {
        }
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public String kind() { return "gdi"; }

    @Override
    public void grab(Shot into) {
        try {
            var ok = (int) BitBlt.invokeExact(memDc, 0, 0, width, height, screenDc, 0, 0, SRCCOPY | CAPTUREBLT);
            if (ok == 0) throw new IllegalStateException("BitBlt failed (a locked or secure desktop gives this)");
            drawPointer();
            MemorySegment.copy(bits, JAVA_INT, 0, into.pixels(), 0, width * height);
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    void drawPointer() throws Throwable {
        cursor.set(I, 0, 24);
        if ((int) GetCursorInfo.invokeExact(cursor) == 0 || (cursor.get(I, 4) & CURSOR_SHOWING) == 0) return;
        var handle = cursor.get(P, 8);
        var x = cursor.get(I, 16);
        var y = cursor.get(I, 20);
        if ((int) GetIconInfo.invokeExact(handle, icon) != 0) {
            x -= icon.get(I, 4);
            y -= icon.get(I, 8);
            for (var bmp : List.of(icon.get(P, 16), icon.get(P, 24)))
                if (!bmp.equals(NULL)) { var ignored = (int) DeleteObject.invokeExact(bmp); }
        }
        var ignored = (int) DrawIconEx.invokeExact(memDc, x, y, handle, 0, 0, 0, NULL, DI_NORMAL);
    }

    @Override
    public void close() {
        try {
            var a = (MemorySegment) SelectObject.invokeExact(memDc, old);
            var b = (int) DeleteObject.invokeExact(bitmap);
            var c = (int) DeleteDC.invokeExact(memDc);
            var d = (int) ReleaseDC.invokeExact(NULL, screenDc);
        } catch (Throwable ignored) {
        } finally {
            arena.close();
        }
    }
}
