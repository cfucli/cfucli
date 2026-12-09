package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.NamedPipeServer;
import leasegate.core.win.PeerIdentity;
import leasegate.transport.LeasePlatform;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Real nodes of one scratch home: "ha" holds the vault open; "hb" and "hc" start locked and ask ha for it instead of
 *  the passphrase. The key goes only to the window ha trusts (for a node in its own process) and to the process that
 *  window started and named to ha right after (re-audit 1, N1): never on an approval in the window (H1), never to a
 *  child of the trusted window that was not named (M1), and a window asks only the node it was told to, so a fake node
 *  file in run/ hears nothing. Handed over, the asker also trusts the windows ha trusts. */
class DelegatedUnlockTest {

    static final String PASS = "correct horse";
    static String home;
    static NodeServer a, b, c;
    static final AtomicInteger asked = new AtomicInteger();
    static final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    static final PeerIdentity other = PeerIdentity.resolve(ProcessHandle.current().parent().orElseThrow().pid());

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("delegated-test").toString());
        Vault.create(PASS.toCharArray());
        a = NodeServer.start("ha", new NodeService("ha", new Settings().lanDirect(false)));
        b = NodeServer.start("hb", new NodeService("hb", new Settings().lanDirect(false)));
        c = NodeServer.start("hc", new NodeService("hc", new Settings().lanDirect(false)));
        new NodeClient("ha").call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
        a.service.gate.windows.add(other);
        a.service.gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return Optional.of(new Approval.Decision<>(r.chain().get(0), 1, 1, r.requested()));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return Optional.empty();
            }
        });
    }

    @AfterAll
    static void stop() {
        a.close();
        b.close();
        c.close();
        System.setProperty("user.home", home);
    }

    static boolean unlock(NodeServer s) {
        return s.service.dispatch("unlock", Wire.request("unlock", Map.of("delegate", true)).get("args")).path("unlocked").asBoolean();
    }

    static JsonNode ask(String verb, Map<String, Object> args) {
        return NodeCall.exchange(NodeInfo.read("ha").orElseThrow(), Wire.request(verb, args), Duration.ofSeconds(20), w -> {});
    }

    static NodeInfo ha() {
        return NodeInfo.read("ha").orElseThrow();
    }

    /** A window as the trusted window (this test process) starts it: told to ask "ha", and named to "ha" right after. */
    static Process child(boolean named) throws IOException {
        var java = Path.of(System.getProperty("java.home"), "bin", cfucli.relay.Platform.javaExecutable(false)).toString();
        var p = new ProcessBuilder(java, "-Duser.home=" + System.getProperty("user.home"), "--enable-native-access=ALL-UNNAMED",
                "-cp", System.getProperty("java.class.path"), AskVaultKey.class.getName(), DelegatedUnlock.arg(ha()))
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (named) assertTrue(DelegatedUnlock.started(ha(), p.pid()), "ha takes the name from the window it trusts");
        return p;
    }

    static String answer(Process p) throws Exception {
        var out = new String(p.getInputStream().readAllBytes()).strip();
        assertTrue(p.waitFor(90, TimeUnit.SECONDS));
        return out.lines().reduce((x, y) -> y).orElse("");
    }

    @Test
    void neitherAnApprovalNorAForgedParentGetsTheKey() throws Exception {
        a.service.gate.windows.byPid.remove(me.pid());
        b.service.handoverFrom(ha());
        var before = asked.get();
        assertFalse(unlock(b), "asked by a process ha does not trust, named by nobody: refused");
        assertEquals(before, asked.get(), "and nobody is asked in the window: F2 never hands over the key (H1)");
        var r = ask("vaultKey", Map.of("node", "x"));
        assertFalse(r.path("ok").asBoolean(), r.toString());
        assertEquals(Verdict.PASSPHRASE, r.path("code").asText());
        a.service.gate.windows.add(me);
        try {
            assertEquals("refused", answer(child(false)), "a child of the trusted window, same program, not named to ha (M1)");
        } finally {
            a.service.gate.windows.byPid.remove(me.pid());
        }
    }

    /** Re-audit 1, N1 and N2: nothing secret goes to the new window. The trusted window names it to its node right after
     *  starting it; the node hands the key to that process (pid and start time) once, and to nobody else. */
    @Test
    void aWindowTheTrustedWindowStartedAndNamedGetsTheKeyOnce() throws Exception {
        a.service.gate.windows.byPid.remove(me.pid());
        var stranger = child(false);
        assertFalse(DelegatedUnlock.started(ha(), stranger.pid()), "only a window ha trusts can name one");
        assertEquals("refused", answer(stranger));
        a.service.gate.windows.add(me);
        try {
            assertFalse(DelegatedUnlock.started(ha(), ProcessHandle.current().parent().orElseThrow().pid()), "not a child of this window");
            var p = child(true);
            assertEquals("handed", answer(p));
            a.service.gate.windows.byPid.remove(me.pid());
            assertFalse(ask("vaultKey", Map.of("node", "x")).path("ok").asBoolean(), "another process is not the one named");
        } finally {
            a.service.gate.windows.byPid.remove(me.pid());
        }
    }

    @Test
    void aNamedWindowIsHandedItOnceAndWithinAMinute() {
        var w = new SpawnedWindows();
        var self = PeerIdentity.resolve(ProcessHandle.current().pid());
        w.byPid.put(self.pid(), new SpawnedWindows.Entry(self.startInstant().orElseThrow(), Instant.now().plusSeconds(60)));
        assertFalse(w.redeem(new PeerIdentity(self.pid(), self.imagePath(), Optional.of(Instant.EPOCH))), "another process with that pid");
        assertTrue(w.redeem(self));
        assertFalse(w.redeem(self), "once");
        w.byPid.put(self.pid(), new SpawnedWindows.Entry(self.startInstant().orElseThrow(), Instant.now().minusSeconds(1)));
        assertFalse(w.redeem(self), "run out");
    }

    /** The auditor's attack (AuditR1Test proof 2): a node file in run/ that sorts before the real one, served by a pipe of
     *  its own, waiting for a new window to ask it. The window asks only the node it was told to: the fake hears nothing. */
    @Test
    void aFakeNodeFileThatSortsFirstIsNeverAsked() throws Exception {
        Assumptions.assumeTrue(LeasePlatform.WINDOWS, "the fake is a named pipe");
        var endpoint = "cfucli-0fake-" + NodeEndpoint.tag();
        var pipe = new NamedPipeServer(endpoint);
        new NodeInfo("0fake", 1, me.pid(), System.currentTimeMillis(), endpoint, NodeInfo.ownStart()).write();
        var contacted = new CompletableFuture<String>();
        Thread.ofPlatform().daemon().start(() -> {
            var acc = pipe.accept();
            try (var io = acc.io()) {
                contacted.complete(io.readFrame());
                io.writeFrame(Wire.line(Wire.fail("locked").put("code", "locked")));
            }
        });
        a.service.gate.windows.add(me);
        try {
            assertEquals("handed", answer(child(true)), "the real node handed it to the window it was told about");
            assertFalse(contacted.isDone(), "the fake node was never contacted: " + contacted.getNow(null));
        } finally {
            a.service.gate.windows.byPid.remove(me.pid());
            NodeInfo.remove("0fake");
        }
    }

    @Test
    void theTrustedWindowGetsItForANodeInItsOwnProcessUnasked() {
        a.service.gate.windows.add(me);
        c.service.handoverFrom(ha());
        var before = asked.get();
        assertTrue(unlock(c), "the window ha trusts asks for its own in-process node: handed over");
        assertEquals(before, asked.get(), "nobody was asked");
        assertTrue(c.service.gate.trustedWindow(other), "the window ha trusts is trusted by hc too");
        a.service.gate.windows.byPid.remove(me.pid());
    }
}
