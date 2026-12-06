package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** Another cfucli process (a node, a host or join window) asks this node, which has the vault open,
 *  to hand it over, so the human need not type the passphrase again (user, 2026-12-06: "new process
 *  should ask password only if there is no daemon/ui running to approve remotely"). Always asked in
 *  the window, every time, and never covered by a lease: once handed over, the key stays with that
 *  process. With no window to ask, refused at once, and the asker falls back to the passphrase. The
 *  answer also names the windows this node trusts, so they can approve for the new holder too. */
final class VaultHandover {

    static ObjectNode answer(NodeService service, PeerIdentity peer, JsonNode args, Runnable waiting) {
        var gate = service.gate;
        var vault = service.vault.open;
        if (vault == null) return Wire.fail("this node is locked too").put("code", "locked");
        var approver = gate.current();
        if (approver == null) return Wire.fail("no cfucli window is open to approve this").put("code", Verdict.PASSPHRASE);
        waiting.run();
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(ProcessTree.rawChain(peer.pid()));
        var asker = Wire.str(args, "node", "?");
        var label = "cfucli '" + asker + "' (pid " + peer.pid() + ") asks to open the vault without the passphrase";
        var r = new Approval.Request<>(Approval.Kind.ATTESTED, peer, chain, tree, CfuScope.full(label, null), label, null, null);
        if (approver.attest(r).isEmpty()) return Wire.fail("not approved in the cfucli window").put("code", Verdict.NOT_APPROVED);
        var n = Wire.obj().put("key", Base64.getEncoder().encodeToString(vault.handoverKey()));
        var ws = n.putArray("windows");
        gate.windows.live().forEach(w -> ws.addObject().put("pid", w.pid()).put("start", String.valueOf(w.start())));
        return Wire.ok(n);
    }

    private VaultHandover() {}
}
