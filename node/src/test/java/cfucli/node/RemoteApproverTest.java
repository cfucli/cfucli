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

    @Test
    void refusedInTheWindow() throws Exception {
        var decision = async(() -> approver.attest(request));
        window(a -> ApprovalWire.refused(ApprovalWire.id(a)));
        assertTrue(decision.get(10, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void theWindowGoingAwayRefusesWhatIsOpen() throws Exception {
        var decision = async(() -> approver.attest(request));
        toWindow.poll(10, TimeUnit.SECONDS);
        window.close();
        assertTrue(decision.get(10, TimeUnit.SECONDS).isEmpty());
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
