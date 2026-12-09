package cfucli.app;

import module java.base;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import cfucli.node.RecordConsent;
import org.junit.jupiter.api.*;

import static cfucli.app.ContactPromptHeadlessTest.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Audit M5 on JavaFX's headless platform: the far side's recording is asked every time; keys in the first moments do
 *  nothing, F2 allows, Esc refuses, silence times out. */
class RecordPromptHeadlessTest {

    @BeforeAll
    static void start() throws Exception {
        ContactPromptHeadlessTest.start();
    }

    static RecordPrompt open(Duration limit) throws Exception {
        return onFx(() -> new RecordPrompt(null, "The person connected to session 123 456 789", "wants to record your whole screen", limit));
    }

    static void press(RecordPrompt p, KeyCode k) throws Exception {
        onFx(() -> {
            Event.fireEvent(p.stage.getScene(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false));
            return null;
        });
    }

    @Test
    void f2AllowsOnlyAfterTheFirstMoments() throws Exception {
        var p = open(Duration.ofSeconds(60));
        press(p, KeyCode.F2);
        assertFalse(p.answer.isDone(), "a key already under way answers nothing");
        Thread.sleep(ContactPrompt.DEAF.toMillis() + 300);
        press(p, KeyCode.F2);
        assertEquals(RecordConsent.YES, p.answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    void escRefuses() throws Exception {
        var p = open(Duration.ofSeconds(60));
        Thread.sleep(ContactPrompt.DEAF.toMillis() + 300);
        press(p, KeyCode.ESCAPE);
        assertEquals(RecordConsent.NO, p.answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    void silenceTimesOut() throws Exception {
        var p = open(Duration.ofSeconds(2));
        assertEquals(RecordConsent.TIMEOUT, p.answer.get(10, TimeUnit.SECONDS));
    }
}
