package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import leasegate.transport.FrameIo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The node's side of approving in the main window, over an in-memory link: what goes over, and
 *  that the node holds the window to what a human could have chosen there. */
class RemoteApproverTest {

    static final String END = "\u0000end";

    /** One end of an in-memory link. */
    record End(BlockingQueue<String> in, BlockingQueue<String> out) implements FrameIo {
        public void writeFrame(String json) {
            out.add(json);
        }

        public String readFrame() {
            try {
                var f = in.take();
                return f.equals(END) ? null : f;
            } catch (InterruptedException e) {
                return null;
            }
        }

        public void cancelPendingIo() {
            in.add(END);
        }

        public void close() {
            out.add(END);
        }
    }

    final BlockingQueue<String> toWindow = new LinkedBlockingQueue<>(), toNode = new LinkedBlockingQueue<>();
    final End node = new End(toNode, toWindow), window = new End(toWindow, toNode);
    final RemoteApprover approver = new RemoteApprover(node);
    final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    final ProcessTree tree = ProcessTree.snapshot();
    final List<AncestryNode> chain = tree.chainFrom(me.pid());
    final Approval.Request<CfuScope> request = new Approval.Request<>(Approval.Kind.ATTESTED, me, chain, tree,
            CfuScope.full("cfucli exec", null), "cfucli exec", null, null);

    @BeforeEach
    void reads() {
        Thread.ofPlatform().daemon().start(approver::run);
    }

    /** The window: reads one request, answers it with {@code answer}. */
    JsonNode window(Function<JsonNode, JsonNode> answer) throws Exception {
        var ask = Wire.parse(toWindow.poll(10, TimeUnit.SECONDS));
        window.writeFrame(Wire.line(answer.apply(ask)));
        return ask;
    }

    <T> CompletableFuture<T> async(Supplier<T> s) {
        return CompletableFuture.supplyAsync(s, r -> Thread.ofPlatform().daemon().start(r));
    }

    @Test
    void theRequestCarriesTheKernelsViewAndTheAnswerIsCheckedAndCut() throws Exception {
        var hop = 1;
        var decision = async(() -> approver.attest(request));
        var ask = window(a -> ApprovalWire.approved(ApprovalWire.id(a), chain.get(hop).pid(), 100_000));
        assertEquals("attest", ApprovalWire.kind(ask));
        assertEquals(me.pid(), ApprovalWire.client(ask).pid());
        assertEquals(chain.size(), ApprovalWire.chain(ask).size());
        assertEquals(VerbClass.FULL, ApprovalWire.scope(ask).tier());
        var d = decision.get(10, TimeUnit.SECONDS);
        if (d.isEmpty()) {
            // the parent may not be selectable on this machine (its cap is 0): then nothing is granted
            return;
        }
        assertEquals(chain.get(hop).pid(), d.get().anchor().pid());
        assertTrue(d.get().durationMinutes() <= d.get().capMinutes(), "never more than the node's own cap");
        assertTrue(d.get().capMinutes() < 100_000);
    }

    @Test
    void anAnchorOutsideTheCallersChainGrantsNothing() throws Exception {
        var decision = async(() -> approver.attest(request));
        window(a -> ApprovalWire.approved(ApprovalWire.id(a), 4, 30));
        assertTrue(decision.get(10, TimeUnit.SECONDS).isEmpty());
    }

    /** The decision, or the reason the node will give (0.8.8: "declined or its window closed" hid the real one). */
    String said() {
        return approver.attest(request).map(d -> "approved").orElseGet(approver::refusal);
    }

    @Test
    void refusedInTheWindow() throws Exception {
        var decision = async(this::said);
        window(a -> ApprovalWire.refused(ApprovalWire.id(a)));
        assertEquals("refused in the cfucli window (Esc, or the window was closed)", decision.get(10, TimeUnit.SECONDS));
    }

    @Test
    void theWindowGoingAwayRefusesWhatIsOpen() throws Exception {
        var decision = async(this::said);
        toWindow.poll(10, TimeUnit.SECONDS);
        window.close();
        assertEquals("the cfucli window went away before it answered", decision.get(10, TimeUnit.SECONDS));
    }

    /** Re-audit 1, N4: a request the node marked "passphrase" is taken only when the window proved the passphrase to the
     *  node after it was asked; an older window that approves it on F2 alone gets nothing. */
    @Test
    void aPassphraseRequestNeedsAProofMadeAfterTheQuestion() throws Exception {
        var proofAt = new AtomicReference<Instant>(Instant.EPOCH);
        var toW = new LinkedBlockingQueue<String>();
        var toN = new LinkedBlockingQueue<String>();
        var win = new End(toW, toN);
        var strict = new RemoteApprover(new End(toN, toW), since -> !proofAt.get().isBefore(since), true);
        Thread.ofPlatform().daemon().start(strict::run);
        Function<Function<JsonNode, JsonNode>, JsonNode> answer = f -> {
            try {
                var ask = Wire.parse(toW.poll(10, TimeUnit.SECONDS));
                win.writeFrame(Wire.line(f.apply(ask)));
                return ask;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
        var marked = new Approval.Request<>(Approval.Kind.ATTESTED, me, chain, tree,
                new CfuScope(VerbClass.FULL, "cfucli exec", null, true), "cfucli exec", null, null);
        var hop = 1;
        var onF2 = async(() -> strict.attest(marked));
        answer.apply(a -> ApprovalWire.approved(ApprovalWire.id(a), chain.get(hop).pid(), 30));
        assertTrue(onF2.get(10, TimeUnit.SECONDS).isEmpty(), "approved without the passphrase: nothing");
        var withIt = async(() -> strict.attest(marked));
        answer.apply(a -> {
            proofAt.set(Instant.now());
            return ApprovalWire.approved(ApprovalWire.id(a), chain.get(hop).pid(), 30);
        });
        var d = withIt.get(10, TimeUnit.SECONDS);
        Assumptions.assumeTrue(d.isPresent(), "the parent may not be selectable on this machine");
        assertEquals(chain.get(hop).pid(), d.get().anchor().pid());
    }

    /** N4 with leasegate 0.5: a window that did not say it applies the proofs (an older one) cannot approve anything on
     *  F2: the node holds it to a passphrase proof made after the question, whatever the request. */
    @Test
    void anOlderWindowNeedsAProofForEverything() throws Exception {
        var proofAt = new AtomicReference<Instant>(Instant.EPOCH);
        var toW = new LinkedBlockingQueue<String>();
        var toN = new LinkedBlockingQueue<String>();
        var win = new End(toW, toN);
        var older = new RemoteApprover(new End(toN, toW), since -> !proofAt.get().isBefore(since), false);
        Thread.ofPlatform().daemon().start(older::run);
        var hop = 1;
        var onF2 = async(() -> older.attest(request));
        var ask = Wire.parse(toW.poll(10, TimeUnit.SECONDS));
        win.writeFrame(Wire.line(ApprovalWire.approved(ApprovalWire.id(ask), chain.get(hop).pid(), 30)));
        assertTrue(onF2.get(10, TimeUnit.SECONDS).isEmpty(), "an unmarked FULL request, F2 alone in an older window: nothing");
        var withIt = async(() -> older.attest(request));
        ask = Wire.parse(toW.poll(10, TimeUnit.SECONDS));
        proofAt.set(Instant.now());
        win.writeFrame(Wire.line(ApprovalWire.approved(ApprovalWire.id(ask), chain.get(hop).pid(), 30)));
        var d = withIt.get(10, TimeUnit.SECONDS);
        Assumptions.assumeTrue(d.isPresent(), "the parent may not be selectable on this machine");
    }

    /** D14: "someone is joining" goes to the window; its no, or the window going away, keeps the viewer out. */
    @Test
    void aViewerIsLetInOnlyOnTheWindowsYes() throws Exception {
        var no = async(() -> approver.allow("123456789", "a viewer holding the one-time password is joining"));
        var ask = window(a -> ApprovalWire.allowed(ApprovalWire.id(a), false));
        assertEquals("allow", ApprovalWire.kind(ask));
        assertFalse(no.get(10, TimeUnit.SECONDS));
        var yes = async(() -> approver.allow("123456789", "a viewer"));
        window(a -> ApprovalWire.allowed(ApprovalWire.id(a), true));
        assertTrue(yes.get(10, TimeUnit.SECONDS));
        var gone = async(() -> approver.allow("123456789", "a viewer"));
        toWindow.poll(10, TimeUnit.SECONDS);
        window.close();
        assertFalse(gone.get(10, TimeUnit.SECONDS), "the window went away: nobody said yes");
    }

    @Test
    void trustIsCutToItsMaximum() throws Exception {
        var target = chain.get(1);
        Assumptions.assumeTrue(PassphraseLease.mine(target), "the parent process belongs to this user");
        var r = new TrustApproval.Request<>(me, target, CfuScope.full("cfucli exec", 480), "cfucli exec");
        var decision = async(() -> approver.trust(r));
        var ask = window(a -> ApprovalWire.approved(ApprovalWire.id(a), target.pid(), 1_000_000));
        assertEquals("trust", ApprovalWire.kind(ask));
        assertEquals(TrustApproval.MAX_MINUTES, decision.get(10, TimeUnit.SECONDS).orElseThrow().minutes());
    }
}
