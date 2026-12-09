package cfucli.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The font the embedded terminal takes so a host's columns and rows fit the tab. */
class HostFitTest {

    @Test
    void aNarrowTabShrinksTheFontUntilTheHostFits() {
        // 80 columns showing at 13.5 for a 120-column host: two thirds of the size, rounded down to half points
        var size = HostFit.fitted(13.5, 13.5, 80, 40, 120, 30);
        assertEquals(8.5, size);
        assertTrue(80 * 13.5 / size >= 120, "the host's columns fit at that size");
    }

    @Test
    void roomAgainGrowsItBackButNeverPastThePersonsOwnSize() {
        assertEquals(13.5, HostFit.fitted(13.5, 8.5, 200, 60, 120, 30));
        assertEquals(10.0, HostFit.fitted(13.5, 8.5, 150, 60, 120, 30));
    }

    @Test
    void aTabThatFitsLeavesItAlone() {
        assertEquals(13.5, HostFit.fitted(13.5, 13.5, 130, 40, 120, 30));
        assertEquals(10.0, HostFit.fitted(13.5, 10.0, 121, 31, 120, 30), "just fitting: no wobble down");
    }

    @Test
    void neverBelowTheSmallestSize() {
        assertEquals(TerminalTheme.MIN_SIZE, HostFit.fitted(13.5, 13.5, 20, 10, 200, 60));
    }
}
