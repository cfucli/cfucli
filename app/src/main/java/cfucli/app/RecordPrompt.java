package cfucli.app;

import module java.base;
import java.util.function.Supplier;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.*;
import cfucli.node.RecordConsent;

import static luvjfx.Fx.*;

/** The far side of a session asks to record this screen: asked here every time (audit M5, user: "Ask there every
 *  time"). F2 or the Allow button records, Esc, N or the Refuse button refuses; keys and clicks are ignored for the first
 *  two seconds, so typing already under way cannot answer it; silence refuses when the time is up. */
final class RecordPrompt {

    static final Duration LIMIT = Duration.ofSeconds(60);

    final CompletableFuture<RecordConsent> answer = new CompletableFuture<>();
    final Stage stage = new Stage(StageStyle.UTILITY);
    final AtomicLong opened = new AtomicLong(System.nanoTime());

    /** Blocks the calling thread (never the FX thread) until the person answers or the time is up. */
    static RecordConsent ask(Supplier<Window> owner, String who, String detail) {
        var prompt = new CompletableFuture<RecordPrompt>();
        Platform.runLater(() -> {
            try {
                prompt.complete(new RecordPrompt(owner == null ? null : owner.get(), who, detail, LIMIT));
            } catch (RuntimeException e) {
                prompt.completeExceptionally(e);
            }
        });
        try {
            return prompt.get(30, TimeUnit.SECONDS).answer.get(LIMIT.toSeconds() + 10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RecordConsent.TIMEOUT;
        } catch (ExecutionException e) {
            return RecordConsent.NOBODY;
        } catch (TimeoutException e) {
            return RecordConsent.TIMEOUT;
        }
    }

    RecordPrompt(Window owner, String who, String detail, Duration limit) {
        var left = new AtomicLong(limit.toSeconds());
        var countdown = label("").styleClass("subtitle");
        var root = vbox($ -> $.spacing(12).padding(18)).nodes(
                label("Record your screen?").styleClass("title"),
                FxConsentGate.wrapped(who + " " + detail),
                FxConsentGate.wrapped("While it records, cfucli shows a red REC here and on their side. Here F2 allows, Esc refuses."),
                countdown,
                hbox($ -> $.spacing(10)).nodes(
                        button("F2  Allow recording").styleClass("primary").onAction(e -> {
                            if (Physical.byHand(e) && armed()) decide(RecordConsent.YES);
                        }),
                        button("Esc  Refuse").styleClass("danger").onAction(e -> decide(RecordConsent.NO))));
        var scene = Physical.guard(scene(root));
        Ui.dress(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            e.consume();
            if (!armed()) return;
            if (Keys.plain(e, KeyCode.F2)) decide(RecordConsent.YES);
            else if (Keys.plain(e, KeyCode.N) || Keys.plain(e, KeyCode.ESCAPE)) decide(RecordConsent.NO);
        });
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            // with no window to sit on it must not open behind whatever the person is doing
            stage.setAlwaysOnTop(true);
        }
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle("cfucli - record your screen?");
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> decide(RecordConsent.NO));
        var ticker = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> {
            var n = left.decrementAndGet();
            countdown.text(waiting(n));
            if (n <= 0) decide(RecordConsent.TIMEOUT);
        }));
        ticker.setCycleCount(Animation.INDEFINITE);
        countdown.text(waiting(left.get()));
        ticker.play();
        stage.setOnHidden(e -> {
            ticker.stop();
            answer.complete(RecordConsent.NO);
        });
        stage.setOnShown(e -> DarkTitleBar.apply(stage));
        stage.show();
        opened.set(System.nanoTime());
    }

    boolean armed() {
        return System.nanoTime() - opened.get() >= ContactPrompt.DEAF.toNanos();
    }

    void decide(RecordConsent c) {
        if (c == RecordConsent.YES && !Physical.confirmed("record your screen", "Your whole screen is recorded.")) return;
        answer.complete(c);
        stage.close();
    }

    static String waiting(long seconds) {
        return "Not recording unless you allow it: this closes and refuses in " + Math.max(0, seconds) + "s.";
    }
}
