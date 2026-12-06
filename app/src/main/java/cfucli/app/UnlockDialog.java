package cfucli.app;

import module java.base;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.*;
import cfucli.node.NodeService;
import cfucli.relay.Vault;

import static luvjfx.Fx.*;

/** Asks the passphrase when the app starts, so contacts, approvals and the sign-in are usable; the
 *  first time it creates the vault (the passphrase twice). Esc leaves cfucli locked: sessions by
 *  one-time code still work, contacts and the sign-in wait. */
final class UnlockDialog {

    static void showIfLocked(Window owner, NodeService service) {
        if (service.dispatch("vault", com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode()).path("unlocked").asBoolean()) return;
        new UnlockDialog(owner, service);
    }

    UnlockDialog(Window owner, NodeService service) {
        var create = !Vault.exists();
        var stage = new Stage(StageStyle.UTILITY);
        var pass = passwordField($ -> $.promptText(create ? "new passphrase, 6 characters or more" : "passphrase"));
        var again = passwordField($ -> $.promptText("the same again"));
        again.node.setVisible(create);
        again.node.setManaged(create);
        var problem = label("").styleClass("subtitle");
        Runnable submit = () -> {
            var p = pass.node.getText();
            if (create && !p.equals(again.node.getText())) {
                problem.text("The two passphrases differ.");
                return;
            }
            try {
                var a = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("passphrase", p).put("create", create);
                service.dispatch("unlock", a);
                stage.close();
            } catch (RuntimeException e) {
                problem.text(e.getMessage());
                pass.node.clear();
                again.node.clear();
                pass.node.requestFocus();
            }
        };
        pass.node.setOnAction(e -> { if (create) again.node.requestFocus(); else submit.run(); });
        again.node.setOnAction(e -> submit.run());
        var root = vbox($ -> $.spacing(12).padding(18)).nodes(
                label(create ? "Choose a passphrase for cfucli" : "Unlock cfucli").styleClass("title"),
                FxConsentGate.wrapped(create
                        ? "It locks this machine's key, your contacts and your sign-in. It cannot be recovered: forgotten, all of that is lost."
                        : "Your contacts, approvals and sign-in open with it. If cfucli is already unlocked on this machine,"
                          + " approve this window in the cfucli window (F2) instead. Esc leaves cfucli locked; sessions by code still work."),
                pass, again, problem);
        // The passphrase only if nobody approves: an open cfucli on this machine is asked first (PRP 000W).
        if (!create) Thread.ofPlatform().daemon().name("unlock-delegated").start(() -> {
            try {
                var r = service.dispatch("unlock", com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("delegate", true));
                if (r.path("unlocked").asBoolean()) javafx.application.Platform.runLater(stage::close);
            } catch (RuntimeException ignored) {
            }
        });
        var scene = scene(root);
        Ui.dress(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (Keys.plain(e, KeyCode.ESCAPE)) {
                e.consume();
                stage.close();
            }
        });
        if (owner != null) stage.initOwner(owner);
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle(create ? "cfucli - choose a passphrase" : "cfucli - unlock");
        stage.setScene(scene);
        stage.show();
        pass.node.requestFocus();
    }
}
