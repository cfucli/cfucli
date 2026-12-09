package cfucli.app;

import module java.base;
import javafx.scene.input.KeyCode;

/** cfucli's one function-key map (2026-12-09, the user: "fix the f11 conflict too, make it consistent"). A key means
 *  the same thing in every window it appears in: the main window, the session windows (sharing, watching) and the
 *  launcher. A session action has the same key in the main window's connection tab and in a session window. No
 *  combinations. F11 is the one key a terminal never passes on: it hands the function keys to the shell and takes them
 *  back. What has no key here is a button only (Exit cfucli, view only, copy id, font size, clear the view, extend a
 *  lease, sign in and out, the launcher's relay setup and main window).
 *  <p>
 *  Dialogs and questions (an approval, a contact at the door, the passphrase screens, relay setup) are a layer of their
 *  own: while one is up its answers wear their own keys on its buttons, F2 is always yes and Esc always no. */
enum FKey {

    DETAILS(KeyCode.F1, "details"),
    LOCK(KeyCode.F2, "lock them out"),
    ADD_PERSON(KeyCode.F3, "add a person"),
    COPY_INVITE(KeyCode.F4, "copy invite"),
    UPDATE(KeyCode.F5, "check for updates"),
    MATCH_HOST(KeyCode.F6, "match host size"),
    RECORD(KeyCode.F7, "record this screen"),
    END(KeyCode.F8, "end session"),
    SHARE(KeyCode.F9, "share this machine"),
    CONNECT(KeyCode.F10, "connect by id"),
    SHELL_KEYS(KeyCode.F11, "keys to the shell"),
    LOG(KeyCode.F12, "activity log");

    final KeyCode code;
    final String does;

    FKey(KeyCode code, String does) {
        this.code = code;
        this.does = does;
    }

    /** "F4", as legends and buttons show it. */
    String key() {
        return code.getName();
    }

    /** A button's text: the key, then what it does here. */
    String on(String text) {
        return key() + "  " + text;
    }

    static Optional<FKey> of(KeyCode code) {
        return Arrays.stream(values()).filter(k -> k.code == code).findFirst();
    }

    /** Legend pairs (key, words) for these keys, in this order, each with its own words. */
    static String[] legend(FKey... keys) {
        var out = new ArrayList<String>();
        for (var k : keys) {
            out.add(k.key());
            out.add(k.does);
        }
        return out.toArray(String[]::new);
    }
}
