package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.win.PeerIdentity;

/** Another cfucli process (a node, a host or join window) asks this node, which has the vault open, to hand it over, so
 *  the human need not type the passphrase again (user, 2026-12-06). It is the strongest secret cfucli has: with it a
 *  process can open the vault file offline and seal shared leases. So it goes only to the trusted window itself (asking
 *  for a node in its own process: it proved the passphrase here), and to a window that a trusted window started itself
 *  and named to this node right after starting it (SpawnedWindows). Anyone else types the passphrase (audit H1: never on
 *  F2). The answer also names the windows this node trusts, so they can approve for the new holder too. */
final class VaultHandover {

    static final String ELSE = "the vault is handed over only to a window an open cfucli window started itself: type the passphrase";

    static ObjectNode answer(NodeService service, PeerIdentity peer) {
        var gate = service.gate;
        var vault = service.vault.open;
        if (vault == null) return Wire.fail("this node is locked too").put("code", "locked");
        if (gate.windows.covers(peer) || gate.spawned.redeem(peer)) return key(gate, vault);
        return Wire.fail(ELSE).put("code", Verdict.PASSPHRASE);
    }

    /** A window this node trusts names the window it has just started (its child, by pid). */
    static ObjectNode started(NodeService service, PeerIdentity peer, JsonNode args) {
        var gate = service.gate;
        if (service.vault.open == null) return Wire.fail("this node is locked").put("code", "locked");
        if (!gate.windows.covers(peer) && !isThisProcess(peer))
            return Wire.fail("only a cfucli window let in with the passphrase can start windows that need no passphrase")
                    .put("code", Verdict.PASSPHRASE);
        if (!gate.spawned.register(peer, args.path("pid").asLong(-1)))
            return Wire.fail("that process is not a window this one has just started");
        return Wire.ok(Wire.obj().put("registered", true));
    }

    /** The app that holds this node in its own process names the window it just started, with no passphrase to prove: it
     *  is the node. Only the exact process (pid and start time, as the kernel names the caller); not its children, a
     *  hosted shell and what runs in it are gated like anyone else. */
    static boolean isThisProcess(PeerIdentity peer) {
        var me = ProcessHandle.current();
        return peer.pid() == me.pid() && peer.startInstant().equals(me.info().startInstant());
    }

    static ObjectNode key(NodeGate gate, cfucli.relay.Vault vault) {
        var n = Wire.obj().put("key", Base64.getEncoder().encodeToString(vault.handoverKey()));
        var ws = n.putArray("windows");
        gate.windows.live().forEach(w -> ws.addObject().put("pid", w.pid()).put("start", String.valueOf(w.start())));
        return Wire.ok(n);
    }

    private VaultHandover() {}
}
