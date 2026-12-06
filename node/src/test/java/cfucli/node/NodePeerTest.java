package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.transport.LeasePlatform;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The client talks only to the process the node file names (PRP 000W, item 44): a real node on its
 *  real pipe passes; a node file naming another process, or the node's pid with another start time
 *  (a pid reused after the node died), is refused before anything is sent. Runs in a scratch home. */
class NodePeerTest {

    static final String NODE = "peer-check";
    static String home;
    static NodeServer server;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("node-peer").toString());
        Vault.create("correct horse".toCharArray());
        server = NodeServer.start(NODE, new NodeService(NODE, new Settings().lanDirect(false)));
    }

    @AfterAll
    static void stop() {
        server.close();
        System.setProperty("user.home", home);
    }

    @Test
    void theRealNodePasses() {
        var info = NodeInfo.read(NODE).orElseThrow();
        assertEquals(ProcessHandle.current().pid(), info.pid());
        assertNotEquals(0, info.processStart(), "the node file carries its process's start time");
        try (var io = NodeEndpoint.connect(info)) {
            io.writeFrame(Wire.line(Wire.request("status", Map.of())));
            assertTrue(Wire.parse(io.readFrame()).path("ok").asBoolean());
        }
    }

    @Test
    void anotherProcessOnTheEndpointIsRefusedBeforeAnythingIsSent() {
        Assumptions.assumeTrue(LeasePlatform.WINDOWS, "the pid is checked on Windows; macOS and Linux check the user");
        var real = NodeInfo.read(NODE).orElseThrow();
        var other = ProcessHandle.current().parent().orElseThrow().pid();
        var forged = new NodeInfo(NODE, 0, other, real.startedAt(), real.endpoint(), real.processStart());
        var e = assertThrows(NodeException.class, () -> NodeEndpoint.connect(forged));
        assertTrue(e.getMessage().contains("Nothing was sent"), e.getMessage());
        var reused = new NodeInfo(NODE, 0, real.pid(), real.startedAt(), real.endpoint(), real.processStart() - 5000);
        var e2 = assertThrows(NodeException.class, () -> NodeEndpoint.connect(reused));
        assertTrue(e2.getMessage().contains("started at another time"), e2.getMessage());
        assertEquals(NODE, new NodeClient(NODE).call("status", Map.of(), Duration.ofSeconds(20)).path("node").asText(),
                "the node still answers the real client");
    }

    @Test
    void theRules() {
        var me = ProcessHandle.current().info().user();
        var at = Optional.of(Instant.ofEpochMilli(1000));
        var info = new NodeInfo("n", 0, 42, 0, "x", 1000);
        assertTrue(NodePeer.problem(info, 42, me, at).isEmpty());
        assertTrue(NodePeer.problem(info, 43, me, at).isPresent(), "another pid");
        assertTrue(NodePeer.problem(info, 42, Optional.of("someone-else"), at).isPresent(), "another user");
        assertTrue(NodePeer.problem(info, 42, Optional.empty(), at).isPresent(), "a user the OS would not name");
        assertTrue(NodePeer.problem(info, 42, me, Optional.of(Instant.ofEpochMilli(2000))).isPresent(), "another start time");
        assertTrue(NodePeer.problem(new NodeInfo("n", 0, 42, 0, "x", 0), 42, me, Optional.empty()).isEmpty(),
                "a node file from before processStart is checked by pid and user only");
    }
}
