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

    /** {@code then} runs once the vault question is settled: at once when it is open, else when the dialog goes,
     *  unlocked or not. The dialog does not block, so whatever needs the vault must start from there. */
    static void showIfLocked(Window owner, NodeService service, Runnable then) {
        if (service.dispatch("vault", com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode()).path("unlocked").asBoolean()) then.run();
        else if (cfucli.node.AgentRefusal.reason() != null) {
            Dialogs.error(owner, "cfucli", cfucli.node.AgentRefusal.reason());
            then.run();
        } else if (!Vault.exists()) new UnlockDialog(owner, service).stage.setOnHidden(e -> then.run());
        else {
            // an open cfucli window usually answers at once; the box appears only if it does not. While that window is
            // asking the human, the box waits for the answer: one question at a time, not a popup with a box on top
            var asking = new java.util.concurrent.atomic.AtomicBoolean();
            var handed = CompletableFuture.supplyAsync(() -> service.unlockFromAnother(w -> asking.set(true)).path("unlocked").asBoolean());
            Thread.ofPlatform().daemon().name("unlock-wait").start(() -> {
                var open = false;
                try {
                    open = handed.get(3, TimeUnit.SECONDS);
                } catch (TimeoutException late) {
                    try {
                        if (asking.get()) open = handed.get(cfucli.node.NodeClient.APPROVAL_WAIT.toSeconds(), TimeUnit.SECONDS);
                    } catch (Exception ignored) {
                    }
                } catch (Exception ignored) {
                }
                var unlocked = open;
                javafx.application.Platform.runLater(() -> {
                    if (unlocked) {
                        then.run();
                        return;
                    }
                    var dialog = new UnlockDialog(owner, service);
                    dialog.stage.setOnHidden(e -> then.run());
                    handed.thenAccept(ok -> {
                        if (ok) javafx.application.Platform.runLater(dialog.stage::close);
                    });
                });
            });
        }
    }

    final Stage stage = new Stage(StageStyle.UTILITY);

    UnlockDialog(Window owner, NodeService service) {
        var create = !Vault.exists();
        var pass = Secrets.field(create ? "new passphrase, 10 characters or more" : "passphrase");
        var again = Secrets.field("the same again");
        again.setVisible(create);
        again.setManaged(create);
        var problem = label("").styleClass("subtitle");
        Runnable submit = () -> {
            var p = pass.getText();
            if (create && !p.equals(again.getText())) {
                problem.text("The two passphrases differ.");
                return;
            }
            try {
                var a = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("passphrase", p).put("create", create);
                service.dispatch("unlock", a);
                AppNode.proved(service);
                CfuPresence.typed(pass);
                stage.close();
            } catch (RuntimeException e) {
                if (!create && !Vault.exists()) {
                    reopen(owner, service);
                    return;
                }
                problem.text(e.getMessage());
                pass.clear();
                again.clear();
                pass.requestFocus();
            }
        };
        Secrets.onEnter(pass, () -> { if (create) again.requestFocus(); else submit.run(); });
        Secrets.onEnter(again, submit);
        var root = vbox($ -> $.spacing(12).padding(18)).nodes(
                label(create ? "Choose a passphrase for cfucli" : "Unlock cfucli").styleClass("title"),
                FxConsentGate.wrapped(cfucli.node.AgentRefusal.warning() == null ? "" : cfucli.node.AgentRefusal.warning()),
                FxConsentGate.wrapped(create
                        ? "It locks this machine's key, your contacts and your sign-in. It cannot be recovered: forgotten, all of that is lost."
                        : "Your contacts, approvals and sign-in open with it. Esc leaves cfucli locked; sessions by code still work."),
                fx(pass), fx(again), problem);
        Runnable forgot = () -> ForgotPassphrase.show(stage, false, () -> service.dispatch("vault",
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("do", "forget").put("confirm", "RESET")),
                r -> reopen(owner, service));
        if (!create) root.add(button("F4  Forgot passphrase").onAction(e -> forgot.run()));
        var scene = Physical.guard(scene(root));
        Ui.dress(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (Keys.plain(e, KeyCode.ESCAPE)) {
                e.consume();
                stage.close();
            } else if (!create && Keys.plain(e, KeyCode.F4)) {
                e.consume();
                forgot.run();
            }
        });
        if (owner != null) stage.initOwner(owner);
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle(create ? "cfucli - choose a passphrase" : "cfucli - unlock");
        stage.setScene(scene);
        stage.setOnShown(e -> DarkTitleBar.apply(stage));
        stage.show();
        pass.requestFocus();
    }

    /** The vault was reset (here, or by another cfucli meanwhile): the same box asks a new passphrase, and what waits
     *  on this one waits on that one. */
    void reopen(Window owner, NodeService service) {
        var next = new UnlockDialog(owner, service);
        next.stage.setOnHidden(stage.getOnHidden());
        stage.setOnHidden(null);
        stage.close();
    }
}
