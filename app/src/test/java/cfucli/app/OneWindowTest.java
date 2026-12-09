package cfucli.app;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The first main window holds the home's window lock and answers; a second start asks it to show itself. */
class OneWindowTest {

    static String home;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("one-window-test").toString());
    }

    @AfterAll
    static void stop() {
        System.setProperty("user.home", home);
    }

    @Test
    void theSecondStartShowsTheFirst() {
        assertTrue(OneWindow.isMain(new String[0]));
        assertTrue(OneWindow.isMain(new String[] {"--tray"}));
        assertFalse(OneWindow.isMain(new String[] {"--connect", "ben"}));
        assertFalse(OneWindow.showOther(), "nobody holds the window yet: this start opens it");
        var shown = new AtomicInteger();
        OneWindow.serve(shown::incrementAndGet);
        assertTrue(OneWindow.ask(), "the holder answered");
        assertEquals(1, shown.get());
        assertTrue(OneWindow.ask());
        assertEquals(2, shown.get());
    }
}
