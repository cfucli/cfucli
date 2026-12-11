package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.*;

import static cfucli.app.MainWindow.*;

/** "Forgot passphrase" (PRP 0018), from the main window's unlock screen and from the unlock box a session window
 *  shows: nobody can recover it, so the way on is a new vault. It says what is lost and that every contact must add
 *  this machine again, and goes on only once the word reset is typed (any case: capitals need Shift). */
final class ForgotPassphrase {

    static final String WORD = "reset";

    /** {@code reset} does it, off the screen thread (the node's vault forget); {@code done} runs on the screen
     *  thread after it worked. {@code unlockedNow}: cfucli is unlocked, so there is nothing to reset from here. */
    static void show(Window owner, boolean unlockedNow, Supplier<JsonNode> reset, Consumer<JsonNode> done) {
        var dlg = new Stage();
        dlg.setResizable(false);
        if (owner != null && owner.isShowing()) {
            dlg.initOwner(owner);
            dlg.initModality(Modality.WINDOW_MODAL);
        }
        dlg.setTitle("cfucli - forgot passphrase");
        var box = new VBox(10, h3("Forgot your passphrase?"));
        box.getChildren().addAll(unlockedNow ? unlocked(dlg) : confirm(dlg, reset, done));
        box.getStyleClass().add("dlgwin");
        box.setPrefWidth(560);
        var scene = Physical.guard(new Scene(box));
        scene.getStylesheets().add(MainWindow.class.getResource("/cfucli/app/window.css").toExternalForm());
        Keys.noMnemonics(box);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                dlg.close();
            }
        });
        dlg.setScene(scene);
        dlg.setOnShown(e -> {
            DarkTitleBar.apply(dlg);
            box.lookupAll(".text-field").stream().findFirst().ifPresent(javafx.scene.Node::requestFocus);
        });
        dlg.show();
    }

    static List<javafx.scene.Node> confirm(Stage dlg, Supplier<JsonNode> reset, Consumer<JsonNode> done) {
        var typed = new TextField();
        typed.setPromptText("type " + WORD);
        var problem = new Label("");
        problem.getStyleClass().add("warn");
        problem.setWrapText(true);
        var go = button("Enter  Start again", true, () -> {});
        go.setDisable(true);
        typed.textProperty().addListener((o, was, now) -> go.setDisable(!WORD.equalsIgnoreCase(now.strip())));
        Runnable submit = () -> {
            if (!WORD.equalsIgnoreCase(typed.getText().strip())) {
                problem.setText("Type the word " + WORD + " to go on, or Esc to keep things as they are.");
                return;
            }
            typed.setDisable(true);
            go.setDisable(true);
            problem.setText("Starting again…");
            Thread.ofPlatform().daemon().name("forgot-passphrase").start(() -> {
                try {
                    var r = reset.get();
                    Platform.runLater(() -> {
                        dlg.close();
                        done.accept(r);
                    });
                } catch (RuntimeException e) {
                    var why = Dialogs.reason(e);
                    Platform.runLater(() -> {
                        problem.setText(why);
                        typed.setDisable(false);
                        go.setDisable(false);
                        typed.requestFocus();
                    });
                }
            });
        };
        go.setOnAction(e -> {
            if (Physical.byHand(e)) submit.run();
        });
        typed.setOnAction(e -> submit.run());
        return List.of(
                note("Nobody can recover it, not even the makers of cfucli. What you can do is start again: cfucli puts this machine's vault aside and you choose a new passphrase."),
                note("Starting again loses what the vault keeps:\n•  your sign-in (you sign in again)\n•  your contacts, with the access passwords and approvals you gave them\n•  this machine's key"),
                warnline("After it this machine is new to everyone you know: each of your contacts must add it again before you can reach each other."),
                note("Your settings and recorded sessions stay as they are. The old vault is kept aside, still locked, in case you remember the passphrase later."),
                note("To go on, type " + WORD + " and press Enter."), typed, problem,
                row(10, go, button("Esc  Cancel", false, dlg::close)));
    }

    /** Unlocked right now: the passphrase was typed since cfucli started, and a reset from here would leave that
     *  cfucli holding the old vault. */
    static List<javafx.scene.Node> unlocked(Stage dlg) {
        return List.of(
                note("cfucli is unlocked right now, so the passphrase was typed since it started: in another cfucli window, or by a cfucli command. If you can still use that window, you do not need to start again."),
                note("To start again with a new passphrase, cfucli must be locked first: restart the computer, open cfucli, and choose Forgot passphrase (F4) on its unlock screen."),
                warnline("Starting again loses your sign-in, your contacts and this machine's key, and each of your contacts must add this machine again."),
                row(10, button("Esc  Close", true, dlg::close)));
    }

    static Label warnline(String t) {
        var l = note(t);
        l.getStyleClass().setAll("label", "warnline");
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    private ForgotPassphrase() {}
}
