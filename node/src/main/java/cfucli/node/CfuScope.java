package cfucli.node;

import leasegate.core.access.Scope;

/** What a lease reaches: READ or FULL. FULL covers READ. {@code detail} (the verb asked for) is
 *  shown to the human but is not part of the match, so one approval covers every verb of its tier
 *  until it ends. */
public record CfuScope(VerbClass tier, String detail, Integer requestedMinutes) implements Scope<CfuScope> {

    public static CfuScope full(String detail, Integer minutes) {
        return new CfuScope(VerbClass.FULL, detail, minutes);
    }

    @Override public boolean covers(CfuScope r) {
        return tier.ordinal() >= r.tier.ordinal();
    }

    @Override public CfuScope narrowedTo(CfuScope r) {
        return new CfuScope(r.tier, r.detail, r.requestedMinutes);
    }

    @Override public int narrowness() {
        return tier == VerbClass.READ ? 1 : 0;
    }
}
