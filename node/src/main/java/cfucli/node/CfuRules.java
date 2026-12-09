package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.access.*;

/** cfucli's own part of leasegate's rules: the three tiers in words, how long each may be approved for, and when the
 *  passphrase is asked as well as F2. */
public final class CfuRules implements LeaseRules<CfuScope> {

    public static final String PRODUCT = "cfucli";

    static final String
            READ_TEXT = "read: status, sessions, contacts and approvals lists",
            CONTENT_TEXT = "read what was recorded: sessions' output, typed keys and commands, the screen",
            FULL_TEXT = "everything: run commands and send keys in sessions, move files, connect, change contacts, hide the window, stop the node";

    /** The user's decision of 2026-12-09 (PRP 001B): the passphrase proves a person is there; approvals are short and may
     *  be asked again. Status and lists up to 4 hours (his choice for a terminal), recorded content and everything else
     *  at most 30 minutes per approval, for any caller, an AI agent or not (audit H4, M3). */
    static final int READ_FROM_A_TERMINAL = 4 * 60, SHORT = 30;

    static int longest(VerbClass tier) {
        return tier == VerbClass.READ ? READ_FROM_A_TERMINAL : SHORT;
    }

    @Override public String product() {
        return PRODUCT;
    }

    @Override public int keyedMaxMinutes(CfuScope scope) {
        return 0;
    }

    /** leasegate 0.5, the user's model (PRP 001B): the passphrase proves a person is at the machine for a while
     *  (presence: up to 4 hours, ended by 30 minutes without this computer's own keyboard or mouse, a lock or sleep).
     *  While present, F2 pressed by hand approves; otherwise the window asks the passphrase, which starts presence again.
     *  A request the node marked ({@link CfuScope#passphrase}) asks it whatever: an agent's, where a program's keys cannot
     *  be told from a person's (NodeGate). Approvals stay short (capByScope) and are asked again. */
    @Override public Proof proof(CfuScope scope, int minutes) {
        return scope.passphrase() ? Proof.PASSPHRASE : Proof.PRESENCE;
    }

    @Override public Proof trustProof(CfuScope scope, int minutes) {
        return proof(scope, minutes);
    }

    @Override public boolean needsPassphrase(CfuScope scope) {
        return scope.passphrase();
    }

    @Override public boolean needsPassphrase(CfuScope scope, int minutes) {
        return scope.passphrase();
    }

    @Override public String passphraseReason(CfuScope scope) {
        return "An AI agent asks for this, and on this system a program's key press cannot be told from a person's.";
    }

    /** Each tier's own ceiling, whatever leasegate's structural caps allow. A terminal's read-only approval is raised to
     *  4 hours (a shell too broad to anchor stays at 0); an AI agent's session gets its tier's ceiling even with its own
     *  tools running under it (they are not breadth). Session roots and terminal hosts stay at 0: leasegate keeps them. */
    @Override public DurationCaps.Result capByScope(DurationCaps.Result base, CfuScope s, AnchorCategory category) {
        var cap = longest(s.tier());
        if (category == AnchorCategory.SHELL_OR_TAB && s.tier() == VerbClass.READ && base.minutes() > 0 && base.minutes() < cap)
            return new DurationCaps.Result(cap, "cfucli, read-only from a terminal");
        if (category == AnchorCategory.AGENT_SESSION && base.minutes() != cap)
            return new DurationCaps.Result(cap, "cfucli, an AI agent's session");
        return base.minutes() > cap ? new DurationCaps.Result(cap, reason(s.tier())) : base;
    }

    static String reason(VerbClass tier) {
        return switch (tier) {
            case READ -> "cfucli, read-only";
            case CONTENT -> "cfucli, what was recorded";
            default -> "cfucli, anything that changes things";
        };
    }

    @Override public List<ScopeLine> describe(CfuScope s) {
        var tier = switch (s.tier()) {
            case READ -> ScopeLine.narrow(READ_TEXT);
            case CONTENT -> ScopeLine.narrow(CONTENT_TEXT);
            default -> ScopeLine.wide(FULL_TEXT);
        };
        return s.detail() == null ? List.of(tier) : List.of(tier, ScopeLine.note("asked for by: " + s.detail()));
    }

    @Override public ScopeLine summary(CfuScope s) {
        return switch (s.tier()) {
            case READ -> ScopeLine.narrow("read");
            case CONTENT -> ScopeLine.narrow("recorded");
            default -> ScopeLine.wide("everything");
        };
    }

    @Override public void writeScope(ObjectNode into, CfuScope s) {
        into.put("tier", s.tier().name());
        if (s.detail() != null) into.put("detail", s.detail());
        if (s.requestedMinutes() != null) into.put("minutes", s.requestedMinutes());
        if (s.passphrase()) into.put("passphrase", true);
    }

    @Override public CfuScope readScope(JsonNode from) {
        return new CfuScope(VerbClass.valueOf(Wire.str(from, "tier", "FULL")), Wire.str(from, "detail", null),
                Wire.boxedInt(from, "minutes"), Wire.bool(from, "passphrase", false));
    }

    @Override public CfuScope stored(CfuScope s) {
        return new CfuScope(s.tier(), s.detail(), null);
    }
}
