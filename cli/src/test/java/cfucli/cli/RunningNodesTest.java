package cfucli.cli;

import module java.base;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review L2, update path: a node file that names some other program is never a reason to end that program. */
class RunningNodesTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("running-nodes-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void aForeignProgramNamedInANodeFileIsLeftRunning() throws Exception {
        var win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        var p = new ProcessBuilder(win ? List.of("ping", "-n", "60", "127.0.0.1") : List.of("sleep", "60"))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
        try {
            var start = p.info().startInstant().orElseThrow().toEpochMilli();
            new NodeInfo("stranger", 1, p.pid(), 5, "cfucli-stranger-x", start, NodeInfo.HEADLESS).write();
            RunningNodes.stopAll();
            assertTrue(p.isAlive(), "not a cfucli process: not ended");
        } finally {
            p.destroyForcibly();
        }
    }
}
