package cfucli.app;

import module java.base;
import javafx.scene.Scene;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.Region;
import leasegate.frame.PhysicalInput;
import leasegate.frame.SecretField;

/** Whether the passphrase typed into the main window's own screen came, every key of it, from this computer's keyboard.
 *  <p>
 *  The main window is not a guarded one (Physical): voice typing, scripts and its terminals must keep working in it, so
 *  {@link SecretField#typedByHand} always says no there. This only looks on. While the passphrase screen shows, each key
 *  is first put to a guarded scene of its own, never shown, which knows a person's key from a program's; then the window
 *  handles it as always. A program's keys still unlock, and still do not start presence. On the screen thread. */
final class HandTyped {

    final Scene judge = new Scene(new Region());
    final Set<SecretField> notByHand = new HashSet<>();
    /** The key being handled now was pressed by hand. */
    boolean now;
    AutoCloseable watching;

    HandTyped(Scene scene, SecretField... fields) {
        judge.setEventDispatcher((e, tail) -> {
            now = PhysicalInput.byHand(judge);
            return e;
        });
        PhysicalInput.guard(judge);
        var usual = scene.getEventDispatcher();
        scene.setEventDispatcher((e, tail) -> {
            if (watching == null || !(e instanceof InputEvent)) return usual.dispatchEvent(e, tail);
            var was = now;
            now = false;
            judge.getEventDispatcher().dispatchEvent(e, tail);
            try {
                return usual.dispatchEvent(e, tail);
            } finally {
                now = was;
            }
        });
        for (var f : fields) f.textProperty().addListener((o, was, is) -> {
            if (is == null || is.isEmpty()) notByHand.remove(f);
            else if (!now) notByHand.add(f);
        });
    }

    boolean byHand(SecretField f) {
        return !f.getText().isEmpty() && !notByHand.contains(f);
    }

    /** On only while the passphrase screen is on screen: leasegate's input hooks, the second witness of where a key came
     *  from, run for as long as this does. */
    void watch(boolean on) {
        if (on == (watching != null)) return;
        if (on) {
            watching = PhysicalInput.watch(at -> {}, away -> {});
            return;
        }
        try {
            watching.close();
        } catch (Exception ignored) {
        }
        watching = null;
    }
}
