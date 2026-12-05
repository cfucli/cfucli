package cfucli.relay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The most specific hide-ip setting wins, and hiding turns off every path that exchanges an address
 *  without touching the node's own settings. */
class HideIpTest {

    @Test
    void mostSpecificWins() {
        var s = new Settings();
        assertFalse(HideIp.resolve(null, null, s), "off when nothing is set");
        s.hideIp(true);
        assertTrue(HideIp.resolve(null, null, s));
        assertFalse(HideIp.resolve(null, false, s), "the contact beats the global setting");
        assertTrue(HideIp.resolve(true, false, s), "the connection beats the contact");
        assertFalse(HideIp.resolve(false, true, s));
    }

    @Test
    void hidingIsACopyWithDirectPathsOff() {
        var s = new Settings();
        s.defaultShell("sh");
        assertSame(s, HideIp.apply(s, null, null));
        var h = HideIp.apply(s, true, null);
        assertNotSame(s, h);
        assertTrue(HideIp.on(h));
        assertFalse(h.lanDirect());
        assertFalse(h.warren());
        assertFalse(WarrenEnd.enabled(h));
        assertEquals("sh", h.defaultShell());
        assertTrue(s.lanDirect(), "the node's settings are untouched");
        assertFalse(HideIp.on(s));
    }
}
