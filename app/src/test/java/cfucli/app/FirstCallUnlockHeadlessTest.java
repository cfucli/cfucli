package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.Vault;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import leasegate.frame.InputOrigin;
import leasegate.frame.SecretField;
import org.junit.jupiter.api.*;

import static cfucli.app.ApprovalWindowHeadlessTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** PRP 001J: the first call of the day, with the app just started and its vault still locked. The caller (a process of
 *  its own) waits for approval before anyone has typed the passphrase. Typed once, in the approval window's own prompt
 *  or on the main window's unlock screen, it must be enough for the waiting call to go through. */
class FirstCallUnlockHeadlessTest {

    static String home, scratch;
    Process caller;

    @BeforeAll
    static void begin() throws Exception {
        home = System.getProperty("user.home");
        ApprovalWindowHeadlessTest.start();
    }

    @AfterAll
    static void end() {
        System.setProperty("user.home", home);
    }

    /** The app's own node as the app takes it, over a vault made earlier and not opened since. */
    @BeforeEach
    void appJustStarted() throws Exception {
        scratch = Files.createTempDirectory("first-call").toString();
        System.setProperty("user.home", scratch);
        Vault.create(PASS.toCharArray());
        KeysByHand.device();
        CfuPresence.CHECKS.clear(); // an approver of another test class would answer for this node
        AppNode.host = AppNode.take();
        AppNode.SETTLED.countDown();
        assertFalse(unlocked(), "the app starts locked");
        caller = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Duser.home=" + scratch,
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                CallFromAnotherProcess.class.getName(), AppNode.NAME, "call", "contact").redirectErrorStream(true).start();
    }

    @AfterEach
    void appGone() throws Exception {
        caller.destroyForcibly().waitFor();
        onFx(() -> {
            List.copyOf(Window.getWindows()).forEach(Window::hide);
            return null;
        });
        CfuPresence.GATE.presence().end("test over");
        CfuPresence.CHECKS.clear();
        cfucli.relay.UnlockBackoff.succeeded();
        AppNode.close();
        KeysByHand.device();
    }

    static boolean unlocked() {
        return AppNode.host().service().dispatch("vault", Wire.obj()).path("unlocked").asBoolean();
    }

    /** The approval window the waiting call raised, past the first moments in which it takes no key. */
    static Stage approval() throws Exception {
        var w = window("request from cfucli contact");
        Thread.sleep(2600);
        return w;
    }

    static Optional<Stage> prompt() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage s && s.isShowing() && s.getTitle() != null
                && s.getTitle().contains("confirm this approval")).map(w -> (Stage) w).findFirst());
    }

    /** Not waited for: F2 may open the passphrase prompt, which keeps the event's handler until it closes. */
    static void f2(Stage s) {
        Platform.runLater(() -> Event.fireEvent(s.getScene(), key(KeyCode.F2)));
    }

    static KeyEvent key(KeyCode k) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false);
    }

    static void type(SecretField into, String text) throws Exception {
        onFx(() -> {
            into.requestFocus();
            for (var c : text.split("")) {
                Event.fireEvent(into.input(), key(KeyCode.A));
                Event.fireEvent(into.input(), new KeyEvent(KeyEvent.KEY_TYPED, c, c, KeyCode.UNDEFINED, false, false, false, false));
            }
            assertEquals(text, into.getText(), "the keys reached the field");
            return null;
        });
    }

    static void enter(SecretField in) throws Exception {
        onFx(() -> {
            Event.fireEvent(in.input(), key(KeyCode.ENTER));
            return null;
        });
    }

    static MainWindow mainWindowAskingToUnlock() throws Exception {
        var w = onFx(() -> {
            var m = new MainWindow();
            m.stage.show();
            return m;
        });
        for (var i = 0; i < 100 && w.shownGate != MainWindow.Gate.UNLOCK; i++) Thread.sleep(100);
        assertEquals(MainWindow.Gate.UNLOCK, w.shownGate);
        return w;
    }

    static void awaitUnlocked() throws Exception {
        for (var i = 0; i < 150 && !unlocked(); i++) Thread.sleep(100);
        assertTrue(unlocked(), "the right passphrase opens the vault");
    }

    String answered() throws Exception {
        assertTrue(caller.waitFor(60, TimeUnit.SECONDS), "the waiting call is answered");
        return new String(caller.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void thePassphraseTypedInTheApprovalPromptUnlocksAndTheCallGoesThrough() throws Exception {
        f2(approval());
        var prompt = window("confirm this approval");
        var field = secret(prompt.getScene().getRoot()).orElseThrow();
        type(field, PASS);
        enter(field);
        var out = answered();
        assertTrue(out.contains("WAITING"), out);
        assertTrue(out.contains("OK "), out);
        assertTrue(unlocked(), "typed once: it unlocked cfucli as well");
    }

    @Test
    void aWrongPassphraseSaysSoAndTheRightOneAfterItIsTaken() throws Exception {
        f2(approval());
        var prompt = window("confirm this approval");
        var field = secret(prompt.getScene().getRoot()).orElseThrow();
        wrong(prompt, field);
        assertFalse(unlocked());
        assertTrue(caller.isAlive(), "a wrong passphrase approves nothing and ends nothing");
        type(field, PASS);
        enter(field);
        assertTrue(answered().contains("OK "));
    }

    static void wrong(Stage prompt, SecretField field) throws Exception {
        type(field, "wrong horse");
        enter(field);
        for (var i = 0; i < 100 && !onFx(() -> field.getText().isEmpty()); i++) Thread.sleep(100);
        assertTrue(shows(prompt, "wrong passphrase"));
    }

    /** After three wrong ones the next try has to wait (UnlockBackoff); a right one typed at once is not called wrong. */
    @Test
    void aRightPassphraseDuringTheWaitAfterWrongOnesIsTaken() throws Exception {
        f2(approval());
        var prompt = window("confirm this approval");
        var field = secret(prompt.getScene().getRoot()).orElseThrow();
        for (var i = 0; i < 3; i++) wrong(prompt, field);
        type(field, PASS);
        enter(field);
        assertTrue(answered().contains("OK "));
    }

    static boolean shows(Stage s, String text) throws Exception {
        return onFx(() -> MainWindowHeadlessTest.texts(s.getScene().getRoot()).contains(text));
    }

    @Test
    void unlockedInTheMainWindowByHandTheWaitingApprovalTakesF2Alone() throws Exception {
        var approval = approval();
        var main = mainWindowAskingToUnlock();
        type(main.pass1, PASS);
        enter(main.pass1);
        awaitUnlocked();
        for (var i = 0; i < 50 && !CfuPresence.GATE.presence().present(); i++) Thread.sleep(100);
        assertTrue(CfuPresence.GATE.presence().present(), "typed by hand here: the person is known to be at this computer");
        f2(approval);
        Thread.sleep(1000);
        assertTrue(prompt().isEmpty(), "the passphrase is not asked a second time");
        assertTrue(answered().contains("OK "));
    }

    /** A program may still unlock the main window (voice typing, a script), but that proves nobody is at the machine. */
    @Test
    void unlockedInTheMainWindowByAProgramTheApprovalStillAsksThePassphrase() throws Exception {
        var approval = approval();
        var main = mainWindowAskingToUnlock();
        KeysByHand.from(InputOrigin.PROGRAM);
        type(main.pass1, PASS);
        enter(main.pass1);
        awaitUnlocked();
        Thread.sleep(1000);
        assertFalse(CfuPresence.GATE.presence().present(), "a program's keys are no proof of a person");
        KeysByHand.device();
        f2(approval);
        window("confirm this approval");
        assertTrue(caller.isAlive());
    }

    /** One key of it from a program is enough for the whole passphrase to prove nothing. */
    @Test
    void partlyTypedByAProgramIsNotByHand() throws Exception {
        var main = mainWindowAskingToUnlock();
        type(main.pass1, PASS.substring(0, 5));
        onFx(() -> {
            main.pass1.setText(PASS);
            return null;
        });
        enter(main.pass1);
        awaitUnlocked();
        Thread.sleep(1000);
        assertFalse(CfuPresence.GATE.presence().present());
    }
}
