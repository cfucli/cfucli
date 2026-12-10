package cfucli.app;

import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Scene;
import leasegate.frame.PhysicalInput;
import leasegate.ui.PassphrasePrompt;

/** cfucli's own questions, and the dialogs that commit something, take only this computer's own keys and clicks: the
 *  rule leasegate 0.5 gives its own windows (PhysicalInput). A program's F2, Enter, Esc or click never reaches them, and
 *  an accessibility Invoke on a button does nothing; typing into a field still works (a password manager, voice typing),
 *  but such a passphrase does not start presence.
 *  <p>
 *  Where the system cannot tell a person's key from a program's (Linux: X11's XTest, also under XWayland), that is no
 *  proof at all (re-audit 2, R2-1): leasegate's windows are put in strict mode (every approval asks the passphrase), and
 *  cfucli's own questions that let someone in, record, or stop everything ask it as well ({@link #confirmed}). */
final class Physical {

    /** Seams for the tests: whether keys prove a person here, and the passphrase step. */
    static volatile BooleanSupplier keysProve = PhysicalInput::verifiable;
    static volatile BiPredicate<String, String> passphraseStep =
            (subtitle, why) -> PassphrasePrompt.confirmOnce(CfuPresence.GATE, FxApprover.BRAND, subtitle, why);

    static Scene guard(Scene s) {
        PhysicalInput.guard(s);
        return s;
    }

    /** For a button's action: whether a key or click by hand is behind it. */
    static boolean byHand(ActionEvent e) {
        return !(e.getSource() instanceof Node n) || PhysicalInput.allows(n);
    }

    /** Once per window process, at start. */
    static void strictWhereKeysProveNothing() {
        if (!PhysicalInput.verifiable()) PhysicalInput.requireVerified(true);
    }

    /** The yes to a question that lets someone in, records, or stops everything: a key by hand where that proves a
     *  person, otherwise the passphrase too. On the screen thread. */
    static boolean confirmed(String subtitle, String why) {
        return keysProve.getAsBoolean() || passphraseStep.test(subtitle,
                why + " On this computer a program's key press cannot be told from yours, so your passphrase confirms it.");
    }

    private Physical() {}
}
