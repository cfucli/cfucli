package cfucli.cli;

import module java.base;
import org.junit.jupiter.api.Test;

import static cfucli.cli.Desktop.Facts;
import static org.junit.jupiter.api.Assertions.*;

/** Whether the cli starts the app or a headless node, decided from injected facts (PRP 001C, phase 2). */
class DesktopTest {

    static Facts on(String os, Map<String, String> env, int winSession, String mac) {
        return new Facts(os, env, () -> winSession, () -> mac);
    }

    @Test
    void windowsNeedsAnInteractiveSession() {
        assertTrue(Desktop.available(on("Windows 11", Map.of(), 1, ""), false, null));
        assertFalse(Desktop.available(on("Windows Server 2022", Map.of(), 0, ""), false, null), "session 0 sees no window");
    }

    @Test
    void macNeedsAnAquaSession() {
        assertTrue(Desktop.available(on("Mac OS X", Map.of(), 0, "Aqua"), false, null));
        assertTrue(Desktop.available(on("Mac OS X", Map.of("SECURITYSESSIONID", "186a5"), 0, ""), false, null));
        assertFalse(Desktop.available(on("Mac OS X", Map.of(), 0, "Background"), false, null), "an ssh login");
    }

    @Test
    void linuxNeedsADisplay() {
        assertTrue(Desktop.available(on("Linux", Map.of("DISPLAY", ":0"), 0, ""), false, null));
        assertTrue(Desktop.available(on("Linux", Map.of("WAYLAND_DISPLAY", "wayland-0"), 0, ""), false, null));
        assertFalse(Desktop.available(on("Linux", Map.of("DISPLAY", " "), 0, ""), false, null));
        assertFalse(Desktop.available(on("Linux", Map.of(), 0, ""), false, null));
    }

    @Test
    void theOverridesWinOnEveryPlatform() {
        var desktop = on("Windows 11", Map.of("CFUCLI_HEADLESS", "1"), 1, "");
        assertFalse(Desktop.available(desktop, false, null), "CFUCLI_HEADLESS=1");
        assertFalse(Desktop.available(on("Windows 11", Map.of("CFUCLI_HEADLESS", "true"), 1, ""), false, null));
        assertTrue(Desktop.available(on("Windows 11", Map.of("CFUCLI_HEADLESS", "0"), 1, ""), false, null));
        assertFalse(Desktop.available(on("Windows 11", Map.of(), 1, ""), true, null), "--headless");
        assertFalse(Desktop.available(on("Windows 11", Map.of(), 1, ""), false, "never"), "app = never");
        assertTrue(Desktop.available(on("Windows 11", Map.of(), 1, ""), false, "auto"));
    }
}
