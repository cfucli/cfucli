package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import cfucli.node.Grant;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The knock prompt of screen 13 on JavaFX's headless platform: keys in the first moments do nothing,
 *  F2 lets in once, F3 gives a lease for the chosen time, F4 asks the passphrase and keeps it, Esc and
 *  silence refuse. */
class ContactPromptHeadlessTest {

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

    static ContactPrompt open(Duration limit) throws Exception {
        return onFx(() -> new ContactPrompt(null, "Carla", "contact Carla (ab:cd, node carla-pc) wants to connect", limit));
    }

    static void press(ContactPrompt p, KeyCode k) throws Exception {
        onFx(() -> {
            Event.fireEvent(p.stage.getScene(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false));
            return null;
        });
    }

    static void settle() throws Exception {
        Thread.sleep(ContactPrompt.DEAF.toMillis() + 300);
    }

    /** Re-audit 2, R2-1: where keys prove no person (Linux), letting a contact in asks the passphrase as well. */
    @Test
    void whereKeysProveNothingLettingSomeoneInAsksThePassphrase() throws Exception {
        var asked = new java.util.concurrent.atomic.AtomicInteger();
        var right = new java.util.concurrent.atomic.AtomicBoolean();
        var keys = Physical.keysProve;
        var step = Physical.passphraseStep;
        Physical.keysProve = () -> false;
        Physical.passphraseStep = (subtitle, why) -> {
            asked.incrementAndGet();
            return right.get();
        };
        try {
            var p = open(Duration.ofSeconds(60));
            settle();
            press(p, KeyCode.F3);
            assertFalse(p.answer.isDone(), "no passphrase, nobody let in");
            right.set(true);
            press(p, KeyCode.F2);
            assertEquals(Grant.ONCE, p.answer.get(5, TimeUnit.SECONDS));
            assertEquals(2, asked.get());
        } finally {
            Physical.keysProve = keys;
            Physical.passphraseStep = step;
        }
    }

    /** leasegate 0.5's rule for cfucli's own questions: a program's F2 or F3 lets nobody in. */
    @Test
    void aProgramsKeysAnswerNothing() throws Exception {
        var p = open(Duration.ofSeconds(60));
        settle();
        try {
            KeysByHand.from(leasegate.frame.InputOrigin.PROGRAM);
            press(p, KeyCode.F2);
            press(p, KeyCode.F3);
            assertFalse(p.answer.isDone(), "a program's keys reached the prompt");
            assertTrue(onFx(() -> leasegate.frame.PhysicalInput.ignored(p.stage.getScene())) >= 2);
            assertEquals(Physical.IGNORED, onFx(() -> {
                var notice = (javafx.scene.control.Label) p.stage.getScene().getProperties().get(Physical.class);
                return notice.isVisible() ? notice.getText() : "(not shown)";
            }), "the prompt says why nothing happened");
        } finally {
            KeysByHand.device();
        }
        press(p, KeyCode.F2);
        assertEquals(Grant.ONCE, p.answer.get(5, TimeUnit.SECONDS), "a key by hand does");
    }

    @Test
    void aKeyInTheFirstMomentsAnswersNothing() throws Exception {
        var p = open(Duration.ofSeconds(60));
        press(p, KeyCode.F2);
        assertFalse(p.answer.isDone());
        settle();
        press(p, KeyCode.F2);
        assertEquals(Grant.ONCE, p.answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    void f3GivesALeaseForTheTimeChosenWithTheArrows() throws Exception {
        var p = open(Duration.ofSeconds(60));
        settle();
        press(p, KeyCode.F3);
        var g = p.answer.get(5, TimeUnit.SECONDS);
        assertTrue(g.allowed());
        assertEquals(Duration.ofHours(4), g.lease(), "4 hours unless chosen otherwise");

        var q = open(Duration.ofSeconds(60));
        settle();
        press(q, KeyCode.DOWN);
        press(q, KeyCode.DOWN);
        press(q, KeyCode.F3);
        assertEquals(Duration.ofHours(8), q.answer.get(5, TimeUnit.SECONDS).lease(), "F3 stops at 8 hours (audit M9)");

        var r = open(Duration.ofSeconds(60));
        settle();
        press(r, KeyCode.UP);
        press(r, KeyCode.UP);
        press(r, KeyCode.F3);
        assertEquals(Duration.ofHours(1), r.answer.get(5, TimeUnit.SECONDS).lease(), "Up stops at the shortest; it wrapped to 30 days");
    }

    @Test
    void f4AsksThePassphraseAndKeepsItWithTheGrant() throws Exception {
        var p = open(Duration.ofSeconds(60));
        settle();
        press(p, KeyCode.F4);
        assertFalse(p.answer.isDone());
        assertTrue(onFx(() -> p.pass.isVisible()));
        onFx(() -> {
            p.pass.setText("correct horse");
            p.pass.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        var g = p.answer.get(5, TimeUnit.SECONDS);
        assertTrue(g.allowed() && g.standing());
        assertArrayEquals("correct horse".toCharArray(), g.passphrase());
        assertEquals(Duration.ofHours(4), g.lease(), "4 hours is the default here too, a year is optional");
    }

    @Test
    void f4OffersLongerTimesUpTo365DaysButNeverForever() throws Exception {
        var p = open(Duration.ofSeconds(60));
        settle();
        press(p, KeyCode.F4);
        press(p, KeyCode.UP);
        press(p, KeyCode.UP);
        onFx(() -> {
            p.pass.setText("correct horse");
            p.pass.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        assertEquals(Duration.ofHours(1), p.answer.get(5, TimeUnit.SECONDS).lease(), "up from 4h: 1h, and it stays there (M9)");
        assertEquals(List.of(1L, 4L, 8L), ContactPrompt.TIMES.stream().map(Duration::toHours).toList());
        assertEquals(List.of(1L, 4L, 8L, 24L, 48L, 168L, 720L, 2160L, 8760L), ContactPrompt.LEASES.stream().map(Duration::toHours).toList());
        assertTrue(ContactPrompt.LEASES.stream().allMatch(d -> d.compareTo(Duration.ofDays(365)) <= 0));
    }

    @Test
    void clickingADurationListOnlyChoosesAndAnswersNothing() throws Exception {
        var p = open(Duration.ofSeconds(60));
        for (var box : List.of(p.times, p.leases)) {
            onFx(() -> {
                Event.fireEvent(box, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5,
                        javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, false, false, true, null));
                return null;
            });
        }
        assertFalse(p.answer.isDone(), "a click on the list must not approve");
        assertFalse(onFx(() -> p.pass.isVisible()), "nor start the lease");
        onFx(() -> {
            p.stage.close();
            return null;
        });
    }

    @Test
    void escRefusesAndSilenceRefuses() throws Exception {
        var p = open(Duration.ofSeconds(60));
        settle();
        press(p, KeyCode.ESCAPE);
        assertEquals(Grant.DENY, p.answer.get(5, TimeUnit.SECONDS));

        var q = open(Duration.ofSeconds(2));
        assertEquals(Grant.DENY, q.answer.get(10, TimeUnit.SECONDS));
    }

    /** Audit N3: a contact never compared gets this visit only; F3 and F4 do nothing, F2 lets in once. */
    @Test
    void anUnverifiedContactIsOfferedThisVisitOnly() throws Exception {
        var p = onFx(() -> new ContactPrompt(null, "x@example.org", "NOT VERIFIED: their machine 1a2b, this machine 3c4d", Duration.ofSeconds(60), true));
        settle();
        press(p, KeyCode.F3);
        press(p, KeyCode.F4);
        assertFalse(p.answer.isDone(), "no time and no lease for a contact not verified");
        press(p, KeyCode.F2);
        assertEquals(Grant.ONCE, p.answer.get(5, TimeUnit.SECONDS));
    }
}
