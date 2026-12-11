package cfucli.app;

import module java.base;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review M3: a node file that names a live process and a kind is not a node unless that process holds the home lock.
 *  A planted file must not make the app give up the name (and offer to send the passphrase there). */
class PlantedNodeFileTest {

    static String home;
    static Process other;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("planted-test").toString());
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        other = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "cfucli.node.IdleJvm").start();
    }

    @AfterAll
    static void restore() {
        other.destroy();
        System.setProperty("user.home", home);
    }

    @Test
    void aLiveFileWithAKindAndNoLockIsALieAndTheNameIsTaken() {
        new NodeInfo("planted", 1, other.pid(), 5, "cfucli-planted-x", 7, NodeInfo.APP).write();
        try (var host = NodeHost.open("planted")) {
            assertEquals(ProcessHandle.current().pid(), NodeInfo.read("planted").orElseThrow().pid(), "the real node wrote the file");
        }
    }

    @Test
    void anOlderNodeThatKnowsNoLockStillHoldsTheNameByItsFile() {
        new NodeInfo("older", 1, other.pid(), 5, "cfucli-older-x", 7).write();
        assertThrows(NodeBusy.class, () -> NodeHost.open("older"));
    }
}
