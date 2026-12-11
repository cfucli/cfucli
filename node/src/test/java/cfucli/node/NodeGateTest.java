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

    /** The chain of this test with hop 2 dressed as an AI agent (its pid and start kept), so the agent rules can be
     *  checked whether or not an agent runs the tests. */
    static List<ProcessTree.RawLink> underAnAgent(PeerIdentity me) {
        var raw = new ArrayList<>(ProcessTree.rawChain(me.pid()));
        Assumptions.assumeTrue(raw.size() >= 4, "too short a process chain");
        var h = raw.get(2);
        raw.set(2, new ProcessTree.RawLink(h.pid(), Path.of(h.imagePath()).resolveSibling("claude.exe").toString(), h.startInstant()));
        return raw;
    }

    Verdict call(List<ProcessTree.RawLink> raw, String verb) {
        return gate.admit(me, () -> raw, verb, json(verb, Map.of()), json(verb, Map.of()), () -> {});
    }

    Approver anchoringAt(int hop, AtomicReference<Approval.Request<CfuScope>> seen) {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                seen.set(r);
                asked.incrementAndGet();
                return Optional.of(new Approval.Decision<>(r.chain().get(hop), 30, 30, r.requested()));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return fail("never the trust window");
            }
        };
    }

    /** Audit H2 and the user's decision (PRP 001B): no more "a day on F2 alone" for an agent. It asks for its own tier.
     *  With leasegate 0.5 a key pressed by hand while the person is present approves it on Windows and macOS; where a
     *  program's key cannot be told from a person's (Linux), its recorded content and everything keep the passphrase. */
    @Test
    void anAgentAsksForItsOwnTierAndThePassphraseWhereKeysProveNothing() {
        var raw = underAnAgent(me);
        var seen = new AtomicReference<Approval.Request<CfuScope>>();
        gate.approver(anchoringAt(2, seen));
        assertEquals("allowed", code(call(raw, "sessions")));
        assertEquals(VerbClass.READ, seen.get().requested().tier());
        assertFalse(seen.get().requested().passphrase(), "status and lists: F2");
        assertEquals(null, seen.get().requested().requestedMinutes(), "no day offered");
        assertEquals("allowed", code(call(raw, "grep")));
        assertEquals(VerbClass.CONTENT, seen.get().requested().tier());
        assertEquals(!NodeGate.KEYS_PROVE_A_PERSON, seen.get().requested().passphrase(), "what was recorded");
        assertEquals("allowed", code(call(raw, "exec")));
        assertEquals(VerbClass.FULL, seen.get().requested().tier());
        assertEquals(!NodeGate.KEYS_PROVE_A_PERSON, seen.get().requested().passphrase(), "everything");
        assertEquals(3, asked.get());
        assertEquals("allowed", code(call(raw, "tail")), "the FULL approval covers what was recorded too");
        assertEquals(3, asked.get());
    }

    @Test
    void withoutAnAgentAnApprovalIsF2Alone() {
        var raw = new ArrayList<>(ProcessTree.rawChain(me.pid()));
        Assumptions.assumeFalse(PassphraseLease.agentAbove(raw), "an AI agent runs these tests");
        var seen = new AtomicReference<Approval.Request<CfuScope>>();
        gate.approver(anchoringAt(1, seen));
        assertEquals("allowed", code(call(raw, "exec")));
        assertFalse(seen.get().requested().passphrase());
    }

    /** Audit M3: a lease anchored above an agent (a terminal's, given before the agent started there) does not cover the
     *  agent's calls. 0.8.8: an answer anchored above the agent is narrowed to the agent, never dropped (it was refused
     *  as "declined", F2 after F2, in real use). */
    @Test
    void aLeaseAboveTheAgentDoesNotCoverIt() {
        var raw = underAnAgent(me);
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(raw);
        gate.engine.grant(me.imagePath(), chain.get(3), 30, CfuScope.full("terminal", null));
        assertEquals(Verdict.PASSPHRASE, code(call(raw, "sessions")), "the shell's lease does not reach the agent");
        var real = ProcessTree.rawChain(me.pid());
        if (PassphraseLease.notAboveAgent(tree.decorate(real), chain.get(3).pid()))
            assertEquals("allowed", code(call(real, "sessions")), "it still covers the chain it was given for");
        var seen = new AtomicReference<Approval.Request<CfuScope>>();
        gate.approver(anchoringAt(3, seen));
        assertEquals("allowed", code(call(raw, "sessions")), "an answer anchored above the agent is taken, narrowed");
        assertTrue(seen.get().requested().detail().contains("from an AI agent"), seen.get().requested().detail());
        assertTrue(gate.engine.activeGrants().stream().anyMatch(g -> g.anchorPid() == chain.get(2).pid() && g.scope().tier() == VerbClass.READ),
                "held by the agent, not by the row above it");
        assertTrue(gate.engine.activeGrants().stream().noneMatch(g -> g.anchorPid() == chain.get(3).pid() && g.scope().tier() == VerbClass.READ),
                "never widened to the row the window chose");
        gate.revokeAll();
        gate.approver(anchoringAt(2, seen));
        assertEquals("allowed", code(call(raw, "sessions")), "at the agent it is");
    }

    /** 0.8.8: a refusal says why, and every answer is in run/approvals.log without anything secret. */
    @Test
    void aRefusalSaysWhyAndEveryAnswerIsLogged() throws IOException {
        gate.approver(approving(false));
        var v = call("exec", Map.of(), Map.of());
        assertEquals(Verdict.NOT_APPROVED, code(v));
        assertEquals("not approved: refused in the cfucli window", ((Verdict.Refuse) v).message());
        gate.approver(null);
        var log = Files.readString(cfucli.relay.Home.subdir("run").resolve("approvals.log"));
        assertTrue(log.contains("refused FULL cfucli exec"), log);
        assertTrue(log.contains(ProcessHandle.current().pid() + ""), "the chain by pid: " + log);
    }

    /** Whatever an approver answers, a grant lasts no longer than its tier allows (H4): a window asking a day gets 30 minutes. */
    @Test
    void anApprovalIsCutToItsTiersCeiling() {
        gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.of(new Approval.Decision<>(r.chain().get(1), 1440, 1440, CfuScope.full("widened", null)));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }
        });
        var raw = ProcessTree.rawChain(me.pid());
        Assumptions.assumeFalse(PassphraseLease.agentAbove(raw) && !PassphraseLease.notAboveAgent(ProcessTree.snapshot().decorate(raw),
                raw.get(1).pid()), "hop 1 above an agent");
        assertEquals("allowed", code(call("sessions", Map.of(), Map.of())));
        var g = gate.engine.activeGrants().getFirst();
        assertTrue(g.expiresAt().isBefore(Instant.now().plus(Duration.ofMinutes(241))), "READ: at most 4 hours");
        assertEquals(VerbClass.READ, g.scope().tier(), "the node's own scope, not the one the window sent back");
        gate.revokeAll();
        assertEquals("allowed", code(call("exec", Map.of(), Map.of())));
        assertTrue(gate.engine.activeGrants().getFirst().expiresAt().isBefore(Instant.now().plus(Duration.ofMinutes(31))), "FULL: 30 minutes");
    }

    /** N4: only a trusted window's passphrase proof counts, and only one made after the moment asked about. */
    @Test
    void aProofCountsForTheTrustedWindowThatMadeItAfterTheQuestion() throws Exception {
        var before = Instant.now();
        gate.proved(me);
        assertFalse(gate.provedSince(me, before), "not a trusted window: its proof is not kept");
        gate.windows.add(me);
        gate.proved(me);
        assertTrue(gate.provedSince(me, before));
        Thread.sleep(5);
        assertFalse(gate.provedSince(me, Instant.now()), "made before the question");
    }

    /** Audit L2: run/keyed-apps.json is not read any more; a corrupt one stopped the node from starting. */
    @Test
    void aCorruptKeyedAppsFileDoesNotStopTheNode() throws IOException {
        var f = cfucli.relay.Home.subdir("run").resolve("keyed-apps.json");
        Files.writeString(f, "{ not json");
        try {
            assertDoesNotThrow(() -> new NodeGate(() -> VaultState.PRESENT, p -> Vault.open(p)));
        } finally {
            Files.delete(f);
        }
    }

    @Test
    void aCommandsOwnPassphraseCountsAsTheProof() {
        assertEquals("allowed", code(call("contact", Map.of("do", "add", "passphrase", PASS), Map.of())));
    }

    /** Review L6: the approver in this process is held to what a window over the pipe is held to: a request marked
     *  "passphrase" is taken only when a passphrase was proved after the question. */
    @Test
    void theLocalApproverCannotApproveAPassphraseRequestWithoutAProof() {
        var scope = new CfuScope(VerbClass.FULL, "cfucli exec", null, true);
        gate.localApprover(approving(true));
        var v = gate.asked(me, ProcessTree.rawChain(me.pid()), scope);
        assertEquals(Verdict.NOT_APPROVED, code(v), "no proof: refused");
        assertTrue(((Verdict.Refuse) v).message().contains("without the passphrase"), ((Verdict.Refuse) v).message());
    }

    @Test
    void theLocalApproverMayApproveAPassphraseRequestAfterAProof() {
        var scope = new CfuScope(VerbClass.FULL, "cfucli exec", null, true);
        var inner = approving(true);
        gate.localApprover(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                gate.localProved();
                return inner.attest(r);
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return inner.trust(r);
            }
        });
        assertEquals("allowed", code(gate.asked(me, ProcessTree.rawChain(me.pid()), scope)));
    }
}
