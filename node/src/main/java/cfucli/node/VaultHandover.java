package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** Another cfucli process (a node, a host or join window) asks this node, which has the vault open,
 *  to hand it over, so the human need not type the passphrase again (user, 2026-12-06: "new process
 *  should ask password only if there is no daemon/ui running to approve remotely"). A window that a
 *  trusted window started itself, or that window asking for a node in its own process, gets it unasked
 *  (user, 2026-12-07: unlock once, at start); anything
 *  else is asked in the window, every time, and never covered by a lease: once handed over, the key stays with that
 *  process. With no window to ask, refused at once, and the asker falls back to the passphrase. The
 *  answer also names the windows this node trusts, so they can approve for the new holder too. */
final class VaultHandover {

    static ObjectNode answer(NodeService service, PeerIdentity peer, JsonNode args, Runnable waiting) {
        var gate = service.gate;
        var vault = service.vault.open;
        if (vault == null) return Wire.fail("this node is locked too").put("code", "locked");
        // The trusted window itself asks for the node it runs in its own process (Home's connect, 0.8.6): it proved
        // the passphrase here and may already do everything, so asking the human again was only noise (2026-12-09).
        if (gate.windows.covers(peer) || startedByTrustedWindow(gate, peer.pid())) return key(gate, vault);
        var approver = gate.current();
        if (approver == null) return Wire.fail("no cfucli window is open to approve this").put("code", Verdict.PASSPHRASE);
        waiting.run();
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(ProcessTree.rawChain(peer.pid()));
        var asker = Wire.str(args, "node", "?");
        var label = "cfucli '" + asker + "' (pid " + peer.pid() + ") asks to open the vault without the passphrase";
        var r = new Approval.Request<>(Approval.Kind.ATTESTED, peer, chain, tree, CfuScope.full(label, null), label, null, null);
        if (approver.attest(r).isEmpty()) return Wire.fail("not approved in the cfucli window").put("code", Verdict.NOT_APPROVED);
        return key(gate, vault);
    }

    /** A direct child, running the same program: a shell inside a session is further down, and a browser
     *  the window opens is another program. */
    static boolean startedByTrustedWindow(NodeGate gate, long pid) {
        var child = ProcessHandle.of(pid);
        var parent = child.flatMap(ProcessHandle::parent);
        if (parent.isEmpty() || !parent.get().info().command().equals(child.get().info().command())) return false;
        return gate.windows.live().stream().anyMatch(w -> w.pid() == parent.get().pid());
    }

    static ObjectNode key(NodeGate gate, cfucli.relay.Vault vault) {
        var n = Wire.obj().put("key", Base64.getEncoder().encodeToString(vault.handoverKey()));
        var ws = n.putArray("windows");
        gate.windows.live().forEach(w -> ws.addObject().put("pid", w.pid()).put("start", String.valueOf(w.start())));
        return Wire.ok(n);
    }

    private VaultHandover() {}
}
