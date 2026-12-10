package cfucli.app;

import module java.base;
import leasegate.core.access.PassphraseGate;
import leasegate.core.access.Presence;
import leasegate.frame.SecretField;
import leasegate.ui.HumanPresence;

/** One presence for this cfucli process (leasegate 0.5): every approval window here reads it, and a passphrase typed by
 *  hand into cfucli's own unlock and passphrase dialogs, or into an approval window's prompt, starts it. While present,
 *  F2 pressed by hand approves (CfuRules.proof); then it is 4 hours at most, and ends after 30 minutes without this
 *  computer's own keyboard or mouse, or on a lock or sleep.
 *  <p>
 *  A passphrase typed into an approval window is checked by every node this process approves for, so each of them sees
 *  the proof it may ask for (the node, not the window, decides when the passphrase is needed: re-audit 1, N4). */
final class CfuPresence {

    static final Map<String, Predicate<String>> CHECKS = new ConcurrentHashMap<>();
    static final PassphraseGate GATE = PassphraseGate.external(CfuPresence::check);
    static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    /** How {@code who} (a node this process approves for) checks a passphrase; replaces an earlier one of the same name. */
    static PassphraseGate checkedBy(String who, Predicate<String> check) {
        CHECKS.put(who, check);
        return GATE;
    }

    static boolean check(String passphrase) {
        var right = false;
        for (var c : List.copyOf(CHECKS.values())) right |= c.test(passphrase);
        return right;
    }

    /** A passphrase cfucli itself asked for was right: presence starts if every key of it was pressed by hand. */
    static void typed(SecretField field) {
        HumanPresence.passphraseTyped(GATE, field.typedByHand());
    }

    /** For the window's status line: short, so it fits beside the keys at 1024 px. */
    static String line() {
        var p = GATE.presence();
        if (p.present()) return p.endsAt().map(t -> "F2 approves until " + HHMM.format(t)).orElse("F2 approves");
        return "F2 asks the passphrase";
    }

    /** The whole reason, for the status line's tooltip. */
    static String why() {
        var p = GATE.presence();
        return p.present() ? "You typed your passphrase here: until then F2 approves without it, unless this computer locks,"
                + " sleeps or goes unused for " + Presence.words(p.idle()) + "." : "Approving asks your passphrase: " + p.reason();
    }

    private CfuPresence() {}
}
