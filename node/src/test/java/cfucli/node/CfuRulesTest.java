package cfucli.node;

import module java.base;
import leasegate.core.access.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The caps cfucli sets through leasegate's hook (user's decision, PRP 001B): status and lists up to 4 hours from a
 *  terminal; recorded content and everything else at most 30 minutes per approval for any caller, an AI agent or not,
 *  an ordinary program or not (audit H4, M3); an agent's own tools do not cut its session; session roots and terminal
 *  hosts never. The passphrase is asked when the node marked the request so, never by duration alone. */
class CfuRulesTest {

    final CfuRules rules = new CfuRules();

    int cap(AnchorCategory c, int hops, int descendants, VerbClass tier) {
        return DurationCaps.compute(c, hops, descendants, new CfuScope(tier, null, null), rules).minutes();
    }

    @Test
    void aTerminalsReadOnlyApprovalLastsFourHoursAndTheRestThirtyMinutes() {
        assertEquals(240, cap(AnchorCategory.SHELL_OR_TAB, 1, 1, VerbClass.READ));
        assertEquals(240, cap(AnchorCategory.SHELL_OR_TAB, 1, 3, VerbClass.READ), "a few processes in the tab");
        assertEquals(30, cap(AnchorCategory.SHELL_OR_TAB, 1, 1, VerbClass.CONTENT), "what was recorded: 30 minutes (M3)");
        assertEquals(30, cap(AnchorCategory.SHELL_OR_TAB, 1, 1, VerbClass.FULL));
        // leasegate 0.5.1 (user, 2026-12-10): breadth only shortens, it never refuses; status and lists keep 4 hours
        assertEquals(240, cap(AnchorCategory.SHELL_OR_TAB, 1, 40, VerbClass.READ), "a broad tab is not refused for status and lists");
        assertEquals(30, cap(AnchorCategory.SHELL_OR_TAB, 1, 40, VerbClass.FULL), "and stays at 30 minutes for the rest");
        assertEquals(0, cap(AnchorCategory.TERMINAL_HOST, 1, 40, VerbClass.READ), "a terminal host is refused by what it is");
    }

    @Test
    void everythingIsThirtyMinutesForAnyCaller() {
        assertEquals(30, cap(AnchorCategory.ORDINARY_PROCESS, 1, 1, VerbClass.FULL), "was a day on F2 alone (H4)");
        assertEquals(30, cap(AnchorCategory.ORDINARY_PROCESS, 1, 1, VerbClass.CONTENT));
        assertEquals(240, cap(AnchorCategory.ORDINARY_PROCESS, 1, 1, VerbClass.READ), "status and lists: 4 hours at most");
        assertEquals(30, cap(AnchorCategory.AGENT_SESSION, 1, 16, VerbClass.FULL), "an agent: was a day (H2)");
        assertEquals(30, cap(AnchorCategory.AGENT_SESSION, 2, 40, VerbClass.FULL), "its own tools do not close it");
        assertEquals(240, cap(AnchorCategory.AGENT_SESSION, 1, 16, VerbClass.READ));
    }

    @Test
    void sessionRootsAndTerminalHostsStayClosed() {
        assertEquals(0, cap(AnchorCategory.SESSION_ROOT, 3, 1, VerbClass.READ));
        assertEquals(0, cap(AnchorCategory.TERMINAL_HOST, 2, 1, VerbClass.READ));
    }

    /** leasegate 0.5: every approval needs a person present (F2 by hand after the passphrase, within 4 hours and 30
     *  minutes of physical idleness), or the passphrase; a request the node marked always the passphrase. */
    @Test
    void presenceForEveryTierAndThePassphraseWhereTheNodeSays() {
        for (var tier : List.of(VerbClass.READ, VerbClass.CONTENT, VerbClass.FULL)) {
            assertEquals(Proof.PRESENCE, rules.proof(new CfuScope(tier, null, null), 30), tier + ": was F2 alone, any time");
            assertEquals(Proof.PRESENCE, rules.trustProof(new CfuScope(tier, null, null), 30));
            assertEquals(Proof.PASSPHRASE, rules.proof(new CfuScope(tier, null, null, true), 1));
        }
    }

    @Test
    void thePassphraseIsAskedWhenTheNodeSaysSo() {
        var plain = new CfuScope(VerbClass.FULL, "cfucli exec", null);
        var marked = new CfuScope(VerbClass.FULL, "cfucli exec", null, true);
        assertFalse(rules.needsPassphrase(plain, 30));
        assertTrue(rules.needsPassphrase(marked, 1));
        assertTrue(rules.needsPassphrase(marked));
        var wire = Wire.obj();
        rules.writeScope(wire, marked);
        assertTrue(rules.readScope(wire).passphrase(), "it reaches the window");
        assertFalse(rules.stored(marked).passphrase());
    }
}
