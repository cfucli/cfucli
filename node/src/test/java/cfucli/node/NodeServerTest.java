package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** A real node on its real user-only endpoint, in a scratch home, called the way the cli calls it:
 *  open verbs answer, a guarded verb asks for the passphrase when no window can approve, the
 *  passphrase is asked once and the call goes through, the window's approval reaches the caller
 *  with a "waiting" note first, and older clients and nodes fail at once with a reason. */
class NodeServerTest {

    static final String PASS = "correct horse", NODE = "gate-e2e";
    static String home;
    static NodeServer server;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("node-e2e").toString());
        Vault.create(PASS.toCharArray());
        server = NodeServer.start(NODE, new NodeService(NODE, new Settings().lanDirect(false)));
    }

    @AfterAll
    static void stop() {
        server.close();
        System.setProperty("user.home", home);
    }

    @Test
    void openVerbsAnswerAndGuardedOnesAskForThePassphrase() {
        var c = new NodeClient(NODE);
        assertEquals(NODE, c.call("status", Map.of(), Duration.ofSeconds(20)).path("node").asText());
        var e = assertThrows(NodeException.class, () -> c.call("sessions", Map.of(), Duration.ofSeconds(20)));
        assertEquals("passphrase", e.code);
        var asked = new AtomicInteger();
        var ok = new NodeClient(NODE).passphrases(why -> {
            asked.incrementAndGet();
            return PASS.toCharArray();
        }).call("sessions", Map.of(), Duration.ofSeconds(30));
        assertNotNull(ok);
        assertEquals(1, asked.get());
        assertNotNull(c.call("leases", Map.of(), Duration.ofSeconds(20)), "the lease the passphrase earned covers the next call");
        server.service.gate.revokeAll();
        var wrong = assertThrows(NodeException.class, () -> new NodeClient(NODE).forcePassphrase(true)
                .passphrases(why -> "wrong horse".toCharArray()).call("lease", Map.of(), Duration.ofSeconds(30)));
        assertEquals("wrong-passphrase", wrong.code);
    }

    @Test
    void theWindowsApprovalArrivesAfterAWaitingNote() {
        var gate = server.service.gate;
        gate.revokeAll();
        gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                pause();
                return Optional.of(new Approval.Decision<>(r.chain().get(1), 10, 10, r.requested()));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                pause();
                return Optional.of(new TrustApproval.Decision<>(10, r.requested()));
            }
        });
        try {
            var notes = new ArrayList<String>();
            var r = new NodeClient(NODE).onWaiting(notes::add).call("leases", Map.of(), Duration.ofSeconds(2));
            assertEquals(1, notes.size(), "the caller is told a human is being asked");
            assertTrue(r.path("approver").asBoolean());
            assertFalse(r.path("leases").isEmpty());
        } finally {
            gate.approver(null);
            gate.revokeAll();
        }
    }

    static void pause() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void anOlderClientGetsAReasonOnTheOldPort() throws IOException {
        var info = NodeInfo.read(NODE).orElseThrow();
        try (var s = new Socket(InetAddress.getLoopbackAddress(), info.port())) {
            s.setSoTimeout(5000);
            s.getOutputStream().write("{\"verb\":\"status\",\"args\":{}}\n".getBytes(StandardCharsets.UTF_8));
            var line = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
            assertTrue(line.contains("needs a newer cfucli"), line);
        }
    }

    @Test
    void anOlderNodeIsNamedNotWaitedOn() throws IOException {
        Files.writeString(NodeInfo.path("old-one"), "{\"node\":\"old-one\",\"port\":1,\"pid\":" + ProcessHandle.current().pid() + "}");
        var e = assertThrows(NodeException.class, () -> new NodeClient("old-one").call("status", Map.of(), Duration.ofSeconds(5)));
        assertTrue(e.getMessage().contains("older cfucli"), e.getMessage());
    }
}
