package cfucli.app;

import module java.base;
import javafx.animation.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.*;
import cfucli.node.Grant;

import static luvjfx.Fx.*;

/** A contact knocking: let them in this once (Y), for 8 hours (L), until revoked (S, asks the
 *  passphrase), or refuse (N, Esc). Keys are ignored for the first two seconds, so typing that was
 *  already under way cannot answer it. Silence means no, as in {@link FxConsentGate}. */
final class ContactPrompt {

    static final Duration LEASE = Duration.ofHours(8), DEAF = Duration.ofSeconds(2);

    final CompletableFuture<Grant> answer = new CompletableFuture<>();
    final Stage stage = new Stage(StageStyle.UTILITY);
    final long opened = System.nanoTime();

    ContactPrompt(Window owner, String contact, String detail, Duration limit) {
        var left = new AtomicLong(limit.toSeconds());
        var countdown = label("").styleClass("subtitle");
        var pass = passwordField($ -> $.promptText("your cfucli passphrase"));
        pass.node.setVisible(false);
        pass.node.setManaged(false);
        var standingHint = label("Type your passphrase, then Enter. Esc goes back.").styleClass("subtitle");
        standingHint.node.setVisible(false);
        standingHint.node.setManaged(false);
        Runnable standing = () -> {
            pass.node.setVisible(true);
            pass.node.setManaged(true);
            standingHint.node.setVisible(true);
            standingHint.node.setManaged(true);
            pass.node.requestFocus();
            stage.sizeToScene();
        };
        pass.node.setOnAction(e -> decide(Grant.standing(pass.node.getText().toCharArray())));

        var root = vbox($ -> $.spacing(12).padding(18)).nodes(
                label(contact + " wants to connect").styleClass("title"),
                label(detail).styleClass("subtitle"),
                FxConsentGate.wrapped("They will see this shell and be able to type into it. You keep typing too, "
                        + "and F2 locks them out at any moment."),
                countdown,
                hbox($ -> $.spacing(10)).nodes(
                        button("This visit  (Y)").styleClass("primary").onAction(e -> decide(Grant.ONCE)),
                        button("8 hours  (L)").onAction(e -> decide(Grant.lease(LEASE))),
                        button("Until revoked  (S)").onAction(e -> standing.run()),
                        button("Refuse  (N)").styleClass("danger").onAction(e -> decide(Grant.DENY))),
                standingHint, pass);

        var scene = scene(root);
        Ui.dress(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (pass.node.isVisible()) {
                if (Keys.plain(e, KeyCode.ESCAPE)) {
                    e.consume();
                    pass.node.clear();
                    pass.node.setVisible(false);
                    pass.node.setManaged(false);
                    standingHint.node.setVisible(false);
                    standingHint.node.setManaged(false);
                    root.node.requestFocus();
                }
                return;
            }
            if (System.nanoTime() - opened < DEAF.toNanos()) {
                e.consume();
                return;
            }
            if (Keys.plain(e, KeyCode.Y) || Keys.plain(e, KeyCode.ENTER)) decide(Grant.ONCE);
            else if (Keys.plain(e, KeyCode.L)) decide(Grant.lease(LEASE));
            else if (Keys.plain(e, KeyCode.S)) standing.run();
            else if (Keys.plain(e, KeyCode.N) || Keys.plain(e, KeyCode.ESCAPE)) decide(Grant.DENY);
            else return;
            e.consume();
        });

        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        }
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle("cfucli - let " + contact + " in?");
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> decide(Grant.DENY));
        var ticker = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> {
            var n = left.decrementAndGet();
            countdown.text(FxConsentGate.waiting(n));
            if (n <= 0) decide(Grant.DENY);
        }));
        ticker.setCycleCount(Animation.INDEFINITE);
        countdown.text(FxConsentGate.waiting(left.get()));
        ticker.play();
        stage.setOnHidden(e -> {
            ticker.stop();
            answer.complete(Grant.DENY);
        });
        stage.show();
    }

    void decide(Grant g) {
        answer.complete(g);
        stage.close();
    }
}
