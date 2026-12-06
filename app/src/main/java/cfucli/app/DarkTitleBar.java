package cfucli.app;

import module java.base;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import javafx.stage.Stage;

/** A dark title bar on Windows, so the window's frame matches its dark theme (user, 2026-12-05).
 *  <p>
 *  Windows 10 (2004 and later) and 11 draw a window's caption dark when DWM attribute 20,
 *  DWMWA_USE_IMMERSIVE_DARK_MODE, is set on it. JavaFX does not expose its window handle, so the
 *  handle is found by a title nobody else uses, set for a moment while the attribute is applied.
 *  Anywhere else, or if any of it fails, the title bar simply stays as the system draws it. */
final class DarkTitleBar {

    static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;

    static void apply(Stage stage) {
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        // No native window to colour when JavaFX runs headless (tests).
        if ("Headless".equals(System.getProperty("glass.platform"))) return;
        var title = stage.getTitle();
        var marker = "cfucli-" + UUID.randomUUID();
        try (var arena = Arena.ofConfined()) {
            stage.setTitle(marker);
            var linker = Linker.nativeLinker();
            var user32 = SymbolLookup.libraryLookup("user32", arena);
            var dwm = SymbolLookup.libraryLookup("dwmapi", arena);
            MethodHandle find = linker.downcallHandle(user32.find("FindWindowW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
            MethodHandle set = linker.downcallHandle(dwm.find("DwmSetWindowAttribute").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            var hwnd = (MemorySegment) find.invoke(MemorySegment.NULL, wide(arena, marker));
            if (hwnd.address() == 0) return;
            var on = arena.allocate(ValueLayout.JAVA_INT);
            on.set(ValueLayout.JAVA_INT, 0, 1);
            var ignored = (int) set.invoke(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, on, 4);
        } catch (Throwable e) {
            System.err.println("[cfucli-app] dark title bar not applied: " + e);
        } finally {
            stage.setTitle(title);
        }
    }

    static MemorySegment wide(Arena arena, String s) {
        var bytes = (s + "\0").getBytes(StandardCharsets.UTF_16LE);
        var seg = arena.allocate(bytes.length);
        seg.copyFrom(MemorySegment.ofArray(bytes));
        return seg;
    }

    private DarkTitleBar() {}
}
