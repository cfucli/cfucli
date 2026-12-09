package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The gate's decisions for this test process as the caller, in a scratch home with a real vault.
 *  The approver is a stand-in that answers at once: approving anchors at the parent process (or,
 *  under an AI agent, trusts the agent), so the next call must pass without asking again. */
class NodeGateTest {

    static final String PASS = "correct horse";
    static String home;

    final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    final AtomicInteger asked = new AtomicInteger();
    NodeGate gate;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("gate-test").toString());
        Vault.create(PASS.toCharArray());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @BeforeEach
    void fresh() {
        gate = new NodeGate(() -> VaultState.PRESENT, p -> Vault.open(p));
    }

    Verdict call(String verb, Map<String, Object> args, Map<String, Object> lease) {
        return gate.admit(me, () -> ProcessTree.rawChain(me.pid()), verb, json(verb, args), json(verb, lease), () -> {});
    }

    static JsonNode json(String verb, Map<String, Object> m) {
        return Wire.request(verb, m).get("args");
    }

    static String code(Verdict v) {
        return v instanceof Verdict.Refuse r ? r.code() : "allowed";
    }

    Approver approving(boolean yes) {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return yes ? Optional.of(new Approval.Decision<>(r.chain().get(1), 10, 10, r.requested())) : Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return yes ? Optional.of(new TrustApproval.Decision<>(10, r.requested())) : Optional.empty();
            }
        };
    }

    @Test
    void openPassesAndTheRestNeedsALease() {
        assertEquals("allowed", code(call("status", Map.of(), Map.of())));
        assertEquals(Verdict.PASSPHRASE, code(call("sessions", Map.of(), Map.of())));
        assertEquals(Verdict.PASSPHRASE, code(call("exec", Map.of(), Map.of())));
    }

    @Test
    void noVaultYetMeansNothingToProve() {
        var open = new NodeGate(() -> VaultState.NONE_YET, p -> fail("nothing to prove against"));
        assertEquals("allowed", code(open.admit(me, () -> ProcessTree.rawChain(me.pid()), "exec", null, null, () -> {})));
    }

    @Test
    void wrongPassphraseIsRefused() {
        assertEquals(Verdict.WRONG, code(call("sessions", Map.of(), Map.of("passphrase", "wrong horse"))));
    }

    @Test
    void theWindowApprovesOnceAndTheLeaseCoversWhatFollows() {
        gate.approver(approving(true));
        assertEquals("allowed", code(call("exec", Map.of(), Map.of())));
        assertEquals("allowed", code(call("sessions", Map.of(), Map.of())));
        assertEquals("allowed", code(call("exec", Map.of(), Map.of())));
        assertEquals(1, asked.get(), "one approval, not one per call");
        gate.revokeAll();
        assertEquals("allowed", code(call("exec", Map.of(), Map.of())));
        assertEquals(2, asked.get(), "after revoking, it asks again");
    }

    @Test
    void refusedInTheWindow() {
        gate.approver(approving(false));
        assertEquals(Verdict.NOT_APPROVED, code(call("exec", Map.of(), Map.of())));
    }

    @Test
    void forceSkipsTheWindow() {
        gate.approver(approving(true));
        assertEquals(Verdict.PASSPHRASE, code(call("exec", Map.of(), Map.of("force", true))));
        assertEquals(0, asked.get());
        assertEquals("allowed", code(call("exec", Map.of(), Map.of("force", true, "passphrase", PASS))));
        assertEquals(0, asked.get());
    }

    /** --ask-passphrase with no window open: the reason is that it was asked for, not that a window is missing (D6). */
    @Test
    void askingForThePassphraseSaysSoEvenWithNoWindow() {
        var v = call("exec", Map.of(), Map.of("force", true));
        assertEquals(Verdict.PASSPHRASE, code(v));
        assertTrue(((Verdict.Refuse) v).message().contains("asked for"), ((Verdict.Refuse) v).message());
    }

    @Test
    void aWindowThatProvesThePassphraseIsTrustedForItsLife() {
        assertFalse(gate.trustedWindow(me));
        assertEquals("allowed", code(call("contact", Map.of(), Map.of("window", true, "passphrase", PASS))));
        assertTrue(gate.trustedWindow(me));
        assertEquals("allowed", code(call("shutdown", Map.of(), Map.of())));
        var other = new PeerIdentity(me.pid(), me.imagePath(), Optional.of(Instant.EPOCH));
        assertFalse(gate.trustedWindow(other), "the same pid with another start time is another process");
    }

    /** Under an AI agent (this runs under one when an agent runs the tests; skipped otherwise): the window's ordinary
     *  approval (F2 alone, no passphrase) for everything, a day offered, never the passphrase trust window. */
    @Test
    void anAgentIsApprovedInTheOrdinaryWindowForEverything() {
        Assumptions.assumeTrue(PassphraseLease.agentAbove(ProcessTree.rawChain(me.pid())), "no AI agent above this test");
        var seen = new AtomicReference<Approval.Request<CfuScope>>();
        var trusts = new AtomicInteger();
        gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                seen.set(r);
                var hop = PassphraseLease.agentHop(r.chain());
                return Optional.of(new Approval.Decision<>(r.chain().get(hop), 60, 1440, r.requested()));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                trusts.incrementAndGet();
                return Optional.empty();
            }
        });
        assertEquals("allowed", code(call("sessions", Map.of(), Map.of())));
        assertEquals(0, trusts.get(), "no trust window, so no passphrase");
        assertEquals(VerbClass.FULL, seen.get().requested().tier());
        assertEquals(PassphraseLease.AGENT_TRUST_OFFER, seen.get().requested().requestedMinutes());
        assertEquals("allowed", code(call("exec", Map.of(), Map.of())), "the same approval covers commands");
    }

    @Test
    void aCommandsOwnPassphraseCountsAsTheProof() {
        assertEquals("allowed", code(call("contact", Map.of("do", "add", "passphrase", PASS), Map.of())));
    }
}
