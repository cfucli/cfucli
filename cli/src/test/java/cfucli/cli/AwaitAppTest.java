package cfucli.cli;

import module java.base;
import cfucli.node.NodeClient;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review L1: an app that exits 0 because a program that is not an app holds window.lock must not make the cli wait out
 *  the whole start time; it is a failure after a short grace, and the caller falls back to the headless node. */
class AwaitAppTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("await-app-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static Process exitsZero() throws IOException {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return new ProcessBuilder(java, "-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    @Test
    void anExitWithZeroAndNoNodeFailsAfterTheGraceNotAfterTheWholeStartTime() throws Exception {
        var p = exitsZero();
        p.waitFor();
        var start = Instant.now();
        var e = assertThrows(Launch.AppDidNotStart.class,
                () -> Launch.awaitApp(p, new NodeClient("no-such-node"), Duration.ofMillis(600), Duration.ofSeconds(30)));
        assertTrue(Duration.between(start, Instant.now()).toSeconds() < 10, "gave up after the grace");
        assertTrue(e.getMessage().contains("window.lock"), e.getMessage());
    }
}
