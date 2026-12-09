package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit L3: the wait after wrong passphrases was kept only in a file any program could delete. It is kept in this
 *  process as well, and the larger count counts. Runs in a scratch home. */
class UnlockBackoffTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("backoff-test").toString());
    }

    @AfterAll
    static void restore() {
        UnlockBackoff.succeeded();
        System.setProperty("user.home", home);
    }

    @Test
    void deletingTheFileDoesNotUndoTheWait() throws IOException {
        for (var i = 0; i < 6; i++) UnlockBackoff.failed();
        assertThrows(IllegalStateException.class, UnlockBackoff::check);
        Files.delete(UnlockBackoff.file());
        var e = assertThrows(IllegalStateException.class, UnlockBackoff::check, "the file is gone; this process remembers");
        assertTrue(e.getMessage().startsWith("Too many wrong passphrases"), e.getMessage());
        UnlockBackoff.succeeded();
        UnlockBackoff.check();
    }
}
