package cfucli.app;

import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Scene;
import leasegate.frame.PhysicalInput;

/** cfucli's own questions, and the dialogs that commit something, take only this computer's own keys and clicks: the
 *  rule leasegate 0.5 gives its own windows (PhysicalInput). A program's F2, Enter, Esc or click never reaches them, and
 *  an accessibility Invoke on a button does nothing; typing into a field still works (a password manager, voice typing),
 *  but such a passphrase does not start presence. */
final class Physical {

    static Scene guard(Scene s) {
        PhysicalInput.guard(s);
        return s;
    }

    /** For a button's action: whether a key or click by hand is behind it. */
    static boolean byHand(ActionEvent e) {
        return !(e.getSource() instanceof Node n) || PhysicalInput.allows(n);
    }

    private Physical() {}
}
