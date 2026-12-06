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
