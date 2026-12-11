package cfucli.app;

import module java.base;
import java.util.function.Supplier;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.*;
import cfucli.node.ConsentGate;
import cfucli.relay.Ids;

import static luvjfx.Fx.*;

/** RustDesk's prompt, on the machine being shared. Asked once per viewer arrival, never per
 *  command - per-command approval would make agentic use unusable and would train the human to
 *  click yes without reading.
 *  <p>
 *  Silence means no. A prompt that opens the channel when nobody is at the keyboard is a backdoor
 *  however it was meant, and this is a tool for a machine that has been compromised once. */
public final class FxConsentGate implements ConsentGate {

    public static final Duration LIMIT = Duration.ofMinutes(2);

    final Supplier<Window> owner;
    final Duration limit;
    final AtomicReference<Stage> open = new AtomicReference<>();

    public FxConsentGate(Supplier<Window> owner) {
        this(owner, LIMIT);
    }

    public FxConsentGate(Supplier<Window> owner, Duration limit) {
        this.owner = owner;
        this.limit = limit;
    }

    @Override
    public boolean allow(String sessionId, String detail) {
        var answer = new CompletableFuture<Boolean>();
        Platform.runLater(() -> ask(sessionId, detail, answer));
        try {
            return answer.get(limit.toSeconds() + 5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Platform.runLater(this::dismiss);
            return false;
        } catch (TimeoutException | ExecutionException e) {
            Platform.runLater(this::dismiss);
            return false;
        }
    }

    /** The far side puts a program or script on this machine (item 70): its own question, F2 by hand, Esc refuses, silence refuses.
     *  It is a speed bump, not a malware check, and the text says so. */
    @Override
    public boolean allowProgram(String sessionId, String detail) {
        var answer = new CompletableFuture<Boolean>();
        Platform.runLater(() -> ask(sessionId, detail, answer, "Someone sends a program to this machine",
                "A program or script can do anything you can. cfucli only looks at the file name, not inside the file, so this is a speed bump and not a malware check. "
                + "Allow it only if you expect it. Here F2 allows, Esc refuses.", "accept a program", "A program or script is saved on this machine."));
        try {
            return answer.get(limit.toSeconds() + 5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Platform.runLater(this::dismiss);
            return false;
        } catch (TimeoutException | ExecutionException e) {
            Platform.runLater(this::dismiss);
            return false;
        }
    }

    /** A contact's knock: the window that also offers a lease or a standing yes. */
    @Override
    public cfucli.node.Grant decide(String contact, String detail) {
        return decide(contact, detail, false);
    }

    /** {@code unverified}: the prompt says the keys were never compared, shows them, and offers this visit only. */
    @Override
    public cfucli.node.Grant decide(String contact, String detail, boolean unverified) {
        return decide(contact, detail, unverified, limit);
    }

    /** {@code until}: the visitor stops waiting then; the prompt closes then and refuses (D13). */
    @Override
    public cfucli.node.Grant decide(String contact, String detail, boolean unverified, Duration until) {
        var open = until.compareTo(limit) < 0 ? until : limit;
        var prompt = new CompletableFuture<ContactPrompt>();
        Platform.runLater(() -> prompt.complete(new ContactPrompt(owner.get(), contact, detail, open, unverified)));
        try {
            return prompt.get(30, TimeUnit.SECONDS).answer.get(open.toSeconds() + 5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return cfucli.node.Grant.DENY;
        } catch (TimeoutException | ExecutionException e) {
            return cfucli.node.Grant.DENY;
        }
    }

    /** The far side asks to record this screen: the record prompt, over the window this gate belongs to. */
    @Override
    public cfucli.node.RecordConsent record(String who, String detail) {
        return RecordPrompt.ask(owner, who, detail);
    }

    void dismiss() {
        var s = open.getAndSet(null);
        if (s != null) s.close();
    }

    void ask(String sessionId, String detail, CompletableFuture<Boolean> answer) {
        ask(sessionId, detail, answer, "Someone is joining this machine",
                "They will see this shell and be able to type into it. You keep typing too, and F2 in the session window locks them out at any moment. Here F2 allows, Esc refuses.",
                "let them join", "Someone joins the shell of this machine.");
    }

    void ask(String sessionId, String detail, CompletableFuture<Boolean> answer, String heading, String explain, String confirmWhat, String confirmBody) {
        var stage = new Stage(StageStyle.UTILITY);
        open.set(stage);
        var left = new AtomicLong(limit.toSeconds());
        var opened = new AtomicLong(System.nanoTime());
        var countdown = label("").styleClass("subtitle");

        var root = vbox($ -> $.spacing(12).padding(18)).nodes(
                label(heading).styleClass("title"),
                label(detail).styleClass("subtitle"),
                label("session " + Ids.prettySessionId(sessionId)).styleClass("mono"),
                wrapped(explain),
                countdown,
                hbox($ -> $.spacing(10)).nodes(
                        button("F2  Allow").styleClass("primary").onAction(e -> {
                            if (Physical.byHand(e) && System.nanoTime() - opened.get() >= ContactPrompt.DEAF.toNanos()) decide(stage, answer, true, confirmWhat, confirmBody);
                        }),
                        button("Esc  Refuse").styleClass("danger").onAction(e -> decide(stage, answer, false))));

        var scene = Physical.guard(scene(root));
        Ui.dress(scene);
        // It opens over the window being typed into: a "y" or an Enter meant for the shell let someone in. So it hears
        // nothing for its first moments, allows only on F2, and refuses on Esc or N (a stray refusal costs nothing).
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            e.consume();
            if (System.nanoTime() - opened.get() < ContactPrompt.DEAF.toNanos()) return;
            if (Keys.plain(e, KeyCode.F2)) decide(stage, answer, true, confirmWhat, confirmBody);
            else if (Keys.plain(e, KeyCode.N) || Keys.plain(e, KeyCode.ESCAPE)) decide(stage, answer, false);
        });

        var w = owner.get();
        if (w != null) {
            stage.initOwner(w);
            stage.initModality(Modality.WINDOW_MODAL);
        }
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle("cfucli - allow access?");
        stage.setScene(scene);
        // Deliberately NOT alwaysOnTop. It is owned by the window being joined and window-modal,
        // so it already sits above that window and opens on the monitor that window is on. Made
        // global-topmost it jumped screens and covered whatever the person was actually working
        // on, which is a poor way to ask a question about a session on another monitor.
        stage.setOnCloseRequest(e -> decide(stage, answer, false));

        var ticker = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> {
            var n = left.decrementAndGet();
            countdown.text(waiting(n));
            if (n <= 0) decide(stage, answer, false);
        }));
        ticker.setCycleCount(Animation.INDEFINITE);
        countdown.text(waiting(left.get()));
        ticker.play();
        stage.setOnHidden(e -> {
            ticker.stop();
            answer.complete(false);
        });
        stage.show();
        opened.set(System.nanoTime());
    }

    void decide(Stage stage, CompletableFuture<Boolean> answer, boolean allowed) {
        decide(stage, answer, allowed, "let them join", "Someone joins the shell of this machine.");
    }

    void decide(Stage stage, CompletableFuture<Boolean> answer, boolean allowed, String confirmWhat, String confirmBody) {
        if (allowed && !Physical.confirmed(confirmWhat, confirmBody)) return;
        open.compareAndSet(stage, null);
        answer.complete(allowed);
        stage.close();
    }

    static String waiting(long seconds) {
        return "Refusing automatically in " + Math.max(0, seconds) + "s if nobody answers.";
    }

    static luvjfx.FxLabel wrapped(String text) {
        return label(text).styleClass("subtitle").attr(l -> {
            l.setWrapText(true);
            l.setMaxWidth(430);
        });
    }
}
