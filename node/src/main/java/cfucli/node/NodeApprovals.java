package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** Leases and standing approvals for contacts. Granting or revoking asks the passphrase, so a
 *  remote shell cannot approve itself. */
final class NodeApprovals {

    final NodeVault vault;

    NodeApprovals(NodeVault vault) {
        this.vault = vault;
    }

    JsonNode op(JsonNode a) {
        var what = Wire.str(a, "do", "list");
        if (what.equals("list")) return list(vault.require().data());
        var v = vault.changing(a);
        var c = Contacts.get(v.data(), Wire.str(a, "name", ""));
        v.update(switch (what) {
            case "grant" -> Approvals.grant(v.data(), c.publicKey(), Wire.bool(a, "standing", false) ? Approvals.MAX
                    : Wire.str(a, "lease", "").isBlank() ? null : Approvals.parse(Wire.str(a, "lease", "")));
            case "extend" -> Wire.str(a, "lease", "").isBlank() ? Approvals.extend(v.data(), c.publicKey())
                    : Approvals.grant(v.data(), c.publicKey(), Approvals.parse(Wire.str(a, "lease", "")));
            case "revoke" -> Approvals.revoke(v.data(), c.publicKey());
            default -> throw new IllegalArgumentException("unknown approvals verb " + what);
        });
        return list(v.data());
    }

    static JsonNode list(VaultData d) {
        var n = Wire.obj();
        var arr = n.putArray("approvals");
        var now = Instant.now();
        for (var ap : d.approvals()) {
            var name = Contacts.byKey(d, ap.publicKey()).map(Contact::name).orElse("(removed contact)");
            var o = arr.addObject().put("name", name).put("granted", ap.granted())
                    .put("expired", !Approvals.ends(ap).isAfter(now)).put("nudge", Approvals.nudge(ap, now));
            o.put("until", Approvals.ends(ap).toString());
        }
        return n;
    }
}
