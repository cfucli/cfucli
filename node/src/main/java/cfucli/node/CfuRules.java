package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.access.*;

/** cfucli's own part of leasegate's rules: the two tiers in words, and no passphrase for an
 *  ordinary approval (F2 is enough; the trust window for an agent asks it, as leasegate's does). */
public final class CfuRules implements LeaseRules<CfuScope> {

    public static final String PRODUCT = "cfucli";

    static final String
            READ_TEXT = "read: sessions and their output, activity, contacts and approvals lists",
            FULL_TEXT = "everything: run commands and send keys in sessions, move files, connect, change contacts, stop the node";

    @Override public String product() {
        return PRODUCT;
    }

    @Override public int keyedMaxMinutes(CfuScope scope) {
        return 0;
    }

    @Override public boolean needsPassphrase(CfuScope scope) {
        return false;
    }

    static final int READ_FROM_A_TERMINAL = 4 * 60, AGENT = 24 * 60;

    /** The user's choices of 2026-12-09, through leasegate 0.4's hook: a terminal's read-only approval lasts up to 4 hours
     *  instead of 30 minutes (anything that changes things is capped as before); an AI agent's session can be approved
     *  for up to a day with F2 alone in the open window, as long as the agent runs (its own shells and tools are not
     *  breadth, so the live-descendant cap does not cut it to 30 minutes or nothing). Session roots and terminal hosts
     *  are never asked here: leasegate keeps them at 0. */
    @Override public DurationCaps.Result capByScope(DurationCaps.Result base, CfuScope s, AnchorCategory category) {
        if (category == AnchorCategory.SHELL_OR_TAB && s.tier() == VerbClass.READ && base.minutes() > 0 && base.minutes() < READ_FROM_A_TERMINAL)
            return new DurationCaps.Result(READ_FROM_A_TERMINAL, "cfucli, read-only from a terminal");
        if (category == AnchorCategory.AGENT_SESSION && base.minutes() < AGENT)
            return new DurationCaps.Result(AGENT, "cfucli, an AI agent's session");
        return base;
    }

    @Override public List<ScopeLine> describe(CfuScope s) {
        var tier = s.tier() == VerbClass.READ ? ScopeLine.narrow(READ_TEXT) : ScopeLine.wide(FULL_TEXT);
        return s.detail() == null ? List.of(tier) : List.of(tier, ScopeLine.note("asked for by: " + s.detail()));
    }

    @Override public ScopeLine summary(CfuScope s) {
        return s.tier() == VerbClass.READ ? ScopeLine.narrow("read") : ScopeLine.wide("everything");
    }

    @Override public void writeScope(ObjectNode into, CfuScope s) {
        into.put("tier", s.tier().name());
        if (s.detail() != null) into.put("detail", s.detail());
        if (s.requestedMinutes() != null) into.put("minutes", s.requestedMinutes());
    }

    @Override public CfuScope readScope(JsonNode from) {
        return new CfuScope(VerbClass.valueOf(Wire.str(from, "tier", "FULL")), Wire.str(from, "detail", null),
                Wire.boxedInt(from, "minutes"));
    }

    @Override public CfuScope stored(CfuScope s) {
        return new CfuScope(s.tier(), s.detail(), null);
    }
}
