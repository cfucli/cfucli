package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;

/** The node's contact verbs. Listing needs the vault unlocked; every change also needs the
 *  passphrase, so a remote shell that reaches the node cannot pin a key of its own choosing. */
final class NodeContacts {

    final NodeVault vault;

    NodeContacts(NodeVault vault) {
        this.vault = vault;
    }

    JsonNode op(JsonNode a) {
        var what = Wire.str(a, "do", "list");
        if (what.equals("list")) return list(vault.require().data());
        // Pinning or forgetting a key decides who is trusted: the passphrase again. Renaming, notes and
        // the hide-ip choice do not.
        // Marking a contact verified (it was pinned on a first meeting by request, audit N3) is trust too.
        var v = (what.equals("add") || what.equals("remove") || what.equals("verify")) ? vault.changing(a) : vault.require();
        var name = Wire.str(a, "name", "");
        v.change(d -> switch (what) {
            // a key pasted by hand was compared by the person adding it; a removed one leaves no mark behind
            case "add" -> {
                var added = Contacts.add(d, name, Wire.str(a, "key", ""), Wire.str(a, "notes", ""));
                yield ContactTrust.verify(added, Contacts.get(added, name).publicKey());
            }
            case "remove" -> ContactTrust.verify(Contacts.remove(d, name), Contacts.get(d, name).publicKey());
            case "verify" -> ContactTrust.verify(d, Contacts.get(d, name).publicKey());
            case "rename" -> Contacts.rename(d, name, Wire.str(a, "to", ""));
            case "note" -> Contacts.note(d, name, Wire.str(a, "notes", ""));
            case "hideIp" -> Contacts.hideIp(d, name, NodeService.hideIp(a));
            default -> throw new IllegalArgumentException("unknown contact verb " + what);
        });
        return list(v.data());
    }

    /** Names and public keys only: nothing secret ever leaves the vault this way. */
    static JsonNode list(VaultData d) {
        var n = Wire.obj();
        var arr = n.putArray("contacts");
        for (var c : d.contacts()) {
            var o = arr.addObject().put("name", c.name()).put("publicKey", c.publicKey()).put("fingerprint", c.fingerprint())
                    .put("notes", c.notes()).put("added", c.added()).put("verified", ContactTrust.verified(d, c.publicKey()));
            if (c.hideIp() == null) o.putNull("hideIp"); else o.put("hideIp", c.hideIp());
        }
        return n;
    }
}
