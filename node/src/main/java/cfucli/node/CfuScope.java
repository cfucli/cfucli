package cfucli.node;

import leasegate.core.access.Scope;

/** What a lease reaches: READ (status and lists), CONTENT (recorded sessions) or FULL. A wider tier covers the narrower
 *  ones. {@code detail} (the verb asked for) is shown to the human but is not part of the match, so one approval covers
 *  every verb of its tier until it ends. {@code passphrase}: the node decided this request is approved only with the
 *  passphrase typed (CfuRules.needsPassphrase), whatever the duration; it is not part of the match either. */
public record CfuScope(VerbClass tier, String detail, Integer requestedMinutes, boolean passphrase) implements Scope<CfuScope> {

    public CfuScope(VerbClass tier, String detail, Integer requestedMinutes) {
        this(tier, detail, requestedMinutes, false);
    }

    public static CfuScope full(String detail, Integer minutes) {
        return new CfuScope(VerbClass.FULL, detail, minutes);
    }

    @Override public boolean covers(CfuScope r) {
        return tier.ordinal() >= r.tier.ordinal();
    }

    @Override public CfuScope narrowedTo(CfuScope r) {
        return new CfuScope(r.tier, r.detail, r.requestedMinutes, r.passphrase);
    }

    @Override public int narrowness() {
        return tier == VerbClass.FULL ? 0 : 1;
    }
}
