package cfucli.app;

import module java.base;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review M3: a node file that names a live process and a kind is not a node unless that process holds the home lock.
 *  A planted file must not make the app give up the name (and offer to send the passphrase there). */
class PlantedNodeFileTest {

    static String home;
    static long other;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("planted-test").toString());
        other = ProcessHandle.current().parent().orElseThrow().pid();
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void aLiveFileWithAKindAndNoLockIsALieAndTheNameIsTaken() {
        new NodeInfo("planted", 1, other, 5, "cfucli-planted-x", 7, NodeInfo.APP).write();
        try (var host = NodeHost.open("planted")) {
            assertEquals(ProcessHandle.current().pid(), NodeInfo.read("planted").orElseThrow().pid(), "the real node wrote the file");
        }
    }

    @Test
    void anOlderNodeThatKnowsNoLockStillHoldsTheNameByItsFile() {
        new NodeInfo("older", 1, other, 5, "cfucli-older-x", 7).write();
        assertThrows(NodeBusy.class, () -> NodeHost.open("older"));
    }

    /** Review I1: a node opened for a session window is a window's node, not "another cfucli app". */
    @Test
    void aSessionWindowsNodeIsStampedWindowNotApp() {
        try (var host = NodeHost.open("sessionwin")) {
            var info = NodeInfo.read("sessionwin").orElseThrow();
            assertEquals(NodeInfo.WINDOW, info.kind());
            assertFalse(info.isApp());
        }
    }
}
