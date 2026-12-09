package cfucli.node;

import module java.base;
import leasegate.core.access.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The caps cfucli sets through leasegate's hook (user, 2026-12-09): read-only from a terminal up to 4 hours, anything
 *  that changes things from a terminal as before (30 minutes), an AI agent's session up to a day even with its own
 *  tools running under it; session roots and terminal hosts never. */
class CfuRulesTest {

    final CfuRules rules = new CfuRules();

    int cap(AnchorCategory c, int hops, int descendants, VerbClass tier) {
        return DurationCaps.compute(c, hops, descendants, new CfuScope(tier, null, null), rules).minutes();
    }

    @Test
    void aTerminalsReadOnlyApprovalLastsFourHours() {
        assertEquals(240, cap(AnchorCategory.SHELL_OR_TAB, 1, 1, VerbClass.READ));
        assertEquals(240, cap(AnchorCategory.SHELL_OR_TAB, 1, 3, VerbClass.READ), "a few processes in the tab");
        assertEquals(30, cap(AnchorCategory.SHELL_OR_TAB, 1, 1, VerbClass.FULL), "changing things: as before");
        assertEquals(0, cap(AnchorCategory.SHELL_OR_TAB, 1, 40, VerbClass.READ), "too broad stays unselectable");
    }

    @Test
    void anAgentsSessionUpToADay() {
        assertEquals(1440, cap(AnchorCategory.AGENT_SESSION, 1, 16, VerbClass.FULL), "a working agent with its own tools");
        assertEquals(1440, cap(AnchorCategory.AGENT_SESSION, 2, 40, VerbClass.FULL));
    }

    @Test
    void sessionRootsAndTerminalHostsStayClosed() {
        assertEquals(0, cap(AnchorCategory.SESSION_ROOT, 3, 1, VerbClass.READ));
        assertEquals(0, cap(AnchorCategory.TERMINAL_HOST, 2, 1, VerbClass.READ));
        assertEquals(1440, cap(AnchorCategory.ORDINARY_PROCESS, 1, 1, VerbClass.FULL), "others untouched");
    }
}
