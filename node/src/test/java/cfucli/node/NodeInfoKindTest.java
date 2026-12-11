package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

class NodeInfoKindTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("kind-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void kindRoundTripsAndAnOlderFileHasNone() throws IOException {
        new NodeInfo("k1", 1, 42, 5, "ep", 7, NodeInfo.APP).write();
        assertTrue(NodeInfo.read("k1").orElseThrow().isApp());
        new NodeInfo("k2", 1, 42, 5, "ep", 7).write();
        assertNull(NodeInfo.read("k2").orElseThrow().kind(), "no kind key is written when there is none");
        Files.writeString(NodeInfo.path("k3"), "{\"node\":\"k3\",\"port\":1,\"pid\":42,\"startedAt\":5,\"endpoint\":\"ep\",\"processStart\":7,\"future\":true}");
        assertNull(NodeInfo.read("k3").orElseThrow().kind(), "unknown keys are ignored, a missing kind is null");
    }
}
