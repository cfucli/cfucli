package cfucli.app;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import leasegate.frame.SecretField;

/** leasegate's passphrase box (hold F9 to see what was typed), the way this window uses it. */
final class Secrets {

    static SecretField field(String prompt) {
        var f = new SecretField();
        f.setPromptText(prompt);
        // the eye is drawn dark grey for a light window; this one is dark
        f.getChildren().get(1).setEffect(new javafx.scene.effect.ColorAdjust(0, 0, 0.6, 0));
        return f;
    }

    /** Enter arrives from whichever of its two inner boxes is showing. */
    static void onEnter(SecretField f, Runnable r) {
        // replaces, as setOnAction would: a screen drawn again must not submit twice
        @SuppressWarnings("unchecked") var before = (EventHandler<ActionEvent>) f.getProperties().get("enter");
        if (before != null) f.removeEventHandler(ActionEvent.ACTION, before);
        EventHandler<ActionEvent> now = e -> r.run();
        f.getProperties().put("enter", now);
        f.addEventHandler(ActionEvent.ACTION, now);
    }

    private Secrets() {}
}
