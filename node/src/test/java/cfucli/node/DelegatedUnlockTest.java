package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Real nodes of one scratch home: "ha" holds the vault open; "hb" and "hc" start locked and ask ha for it instead of
 *  the passphrase. The key goes only to the window ha trusts (for a node in its own process) and to a process that
 *  shows a one-time secret ha gave that window (audit H1, M1): never on an approval in the window, and never to "a
 *  direct child of a trusted window running the same program" (this test process is a java child of a java parent
 *  that ha trusts, which is exactly that forgery). Handed over, the asker also trusts the windows ha trusts. */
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

    @Test
    void neitherAnApprovalNorAForgedParentGetsTheKey() {
        a.service.gate.windows.byPid.remove(me.pid());
        var before = asked.get();
        assertFalse(unlock(b), "this java's parent is a java ha trusts: no longer enough (M1)");
        assertEquals(before, asked.get(), "and nobody is asked in the window: F2 never hands over the key (H1)");
        var r = ask("vaultKey", Map.of("node", "x", "spawnSecret", "made-up"));
        assertFalse(r.path("ok").asBoolean(), r.toString());
        assertEquals(Verdict.PASSPHRASE, r.path("code").asText());
    }

    /** M1 as the audit described it: a process started by the trusted window (here this test process), running the same
     *  program as it (java), asks for the key with no secret. */
    @Test
    void aChildRunningTheSameProgramAsTheTrustedWindowIsNotEnough() throws Exception {
        a.service.gate.windows.add(me);
        try {
            var java = Path.of(System.getProperty("java.home"), "bin", cfucli.relay.Platform.javaExecutable(false)).toString();
            var p = new ProcessBuilder(java, "-Duser.home=" + System.getProperty("user.home"), "-cp", System.getProperty("java.class.path"),
                    AskVaultKey.class.getName(), "ha").redirectErrorStream(true).start();
            var out = new String(p.getInputStream().readAllBytes()).strip();
            assertTrue(p.waitFor(60, TimeUnit.SECONDS));
            assertTrue(out.endsWith(Verdict.PASSPHRASE), "a child of the trusted window, same program, no secret: " + out);
        } finally {
            a.service.gate.windows.byPid.remove(me.pid());
        }
    }

    @Test
    void aWindowStartedWithASecretGetsTheKeyOnce() {
        a.service.gate.windows.byPid.remove(me.pid());
        assertFalse(ask("handoverSecret", Map.of()).path("ok").asBoolean(), "only a trusted window gets a secret to give");
        a.service.gate.windows.add(me);
        var secret = ask("handoverSecret", Map.of()).path("result").path("secret").asText();
        a.service.gate.windows.byPid.remove(me.pid());
        assertTrue(secret.length() >= 40, secret);
        var r = ask("vaultKey", Map.of("node", "x", "spawnSecret", secret));
        assertTrue(r.path("ok").asBoolean(), r.toString());
        assertEquals(32, Base64.getDecoder().decode(r.path("result").path("key").asText()).length);
        assertFalse(ask("vaultKey", Map.of("node", "x", "spawnSecret", secret)).path("ok").asBoolean(), "once only");
    }

    @Test
    void aSecretRunsOut() {
        var s = new SpawnSecrets();
        var secret = s.issue();
        s.byHash.replaceAll((k, v) -> Instant.now().minusSeconds(1));
        assertFalse(s.redeem(secret));
        assertFalse(s.redeem(null));
        assertTrue(s.redeem(s.issue()));
    }

    @Test
    void theTrustedWindowGetsItForANodeInItsOwnProcessUnasked() {
        a.service.gate.windows.add(me);
        var before = asked.get();
        assertTrue(unlock(c), "the window ha trusts asks for its own in-process node: handed over");
        assertEquals(before, asked.get(), "nobody was asked");
        assertTrue(c.service.gate.trustedWindow(other), "the window ha trusts is trusted by hc too");
        a.service.gate.windows.byPid.remove(me.pid());
    }
}
