package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import cfucli.node.*;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import leasegate.frame.SecretField;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** leasegate's approval and trust windows, as the main window shows them for a node, on JavaFX's
 *  headless platform: a request arrives as the node sends it, the window opens in cfucli's colours,
 *  a key in the first moments does nothing, F2 after them approves, Esc refuses, and the trust
 *  window for an agent wants the passphrase. */
class ApprovalWindowHeadlessTest {

    static final String PASS = "correct horse";

    final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    final ProcessTree tree = ProcessTree.snapshot();
    final List<AncestryNode> chain = tree.chainFrom(me.pid());
    final FxApprover fx = new FxApprover("test", PASS::equals);

    @BeforeAll
    static void start() throws Exception {
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
        var up = new CountDownLatch(1);
        try {
            Platform.startup(up::countDown);
        } catch (IllegalStateException alreadyRunning) {
            up.countDown();
        }
        Platform.setImplicitExit(false);
        KeysByHand.device();
        assertTrue(up.await(30, TimeUnit.SECONDS));
    }

    CompletableFuture<Optional<JsonNode>> ask(JsonNode request) {
        return CompletableFuture.supplyAsync(() -> ApproverLink.answer(request, fx), r -> Thread.ofPlatform().daemon().start(r));
    }

    static Stage window(String titlePart) throws Exception {
        for (var i = 0; i < 100; i++) {
            var found = onFx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage s && s.isShowing()
                    && s.getTitle() != null && s.getTitle().contains(titlePart)).map(w -> (Stage) w).findFirst());
            if (found.isPresent()) return found.get();
            Thread.sleep(100);
        }
        throw new AssertionError("no window titled ..." + titlePart + "... opened");
    }

    static void press(Stage s, KeyCode k) throws Exception {
        onFx(() -> {
            Event.fireEvent(s.getScene(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false));
            return null;
        });
    }

    static <T> T onFx(Supplier<T> work) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(work.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(30, TimeUnit.SECONDS);
    }

    /** leasegate 0.5: F2 approves without the passphrase only while a person is present (the passphrase typed by hand
     *  lately). The tests start presence the way a typed passphrase does; their keys are a person's (KeysByHand). Ended
     *  again after each test, so a test that wants the passphrase step gets it. */
    static void present() {
        CfuPresence.GATE.presence().start();
    }

    @AfterEach
    void away() {
        CfuPresence.GATE.presence().end("test over");
    }

    static Optional<SecretField> secret(Node n) {
        if (n instanceof SecretField f) return Optional.of(f);
        if (n instanceof Parent p) for (var c : p.getChildrenUnmodifiable()) {
            var f = secret(c);
            if (f.isPresent()) return f;
        }
        return Optional.empty();
    }

    JsonNode attest() {
        return ApprovalWire.attest(1, new Approval.Request<>(Approval.Kind.ATTESTED, me, chain, tree,
                CfuScope.full("cfucli exec", null), "cfucli exec", null, null));
    }

    @Test
    void aKeyAtFirstDoesNothingAndF2AfterwardsApproves() throws Exception {
        Assumptions.assumeTrue(AnchorSuggestion.suggest(chain, tree) >= 0, "a selectable anchor above this process");
        var answer = ask(attest());
        var w = window("CFUCLI: request from cfucli exec");
        present();
        press(w, KeyCode.F2);
        Thread.sleep(500);
        assertFalse(answer.isDone(), "F2 in the first moments must not approve");
        Thread.sleep(2600);
        press(w, KeyCode.F2);
        var a = answer.get(10, TimeUnit.SECONDS).orElseThrow();
        assertTrue(a.path("ok").asBoolean());
        assertTrue(a.path("minutes").asInt() > 0);
        assertTrue(chain.stream().anyMatch(n -> n.pid() == a.path("anchorPid").asLong()), "the anchor is in the chain");
    }

    @Test
    void escRefuses() throws Exception {
        var answer = ask(attest());
        var w = window("CFUCLI: request from cfucli exec");
        Thread.sleep(2600);
        press(w, KeyCode.ESCAPE);
        assertTrue(answer.get(10, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void theTrustWindowWantsThePassphrase() throws Exception {
        var target = chain.get(1);
        var answer = ask(ApprovalWire.trust(2, new TrustApproval.Request<>(me, target, CfuScope.full("cfucli exec", 480), "cfucli exec")));
        var w = window("CFUCLI: trust");
        var field = secret(w.getScene().getRoot()).orElseThrow();
        Thread.sleep(2600);
        onFx(() -> {
            field.setText("wrong horse");
            return null;
        });
        press(w, KeyCode.F2);
        Thread.sleep(300);
        assertFalse(answer.isDone(), "a wrong passphrase approves nothing");
        onFx(() -> {
            field.setText(PASS);
            return null;
        });
        press(w, KeyCode.F2);
        var a = answer.get(10, TimeUnit.SECONDS).orElseThrow();
        assertEquals(target.pid(), a.path("anchorPid").asLong());
        assertTrue(a.path("minutes").asInt() >= 60);
    }
}
