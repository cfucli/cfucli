package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** "end" on a node with no session says there was nothing to end and succeeds: a script that cleans up must not see a
 *  failure (video agent's D8). */
class EndWithoutSessionTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("end-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void nothingToEndIsNotAFailure() {
        var r = new NodeService("ew", new Settings().lanDirect(false)).dispatch("end", Wire.obj());
        assertFalse(r.path("ended").asBoolean(true));
        assertTrue(r.path("detail").asText().contains("nothing to end"));
    }
}
