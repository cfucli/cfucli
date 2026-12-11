package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.node.NodeException;
import cfucli.node.NodeLink;
import cfucli.node.NodeService;
import cfucli.node.VerbClass;
import cfucli.node.Wire;

/** The window's way to the node that lives in its own process: the verb goes straight to the node's dispatch, not
 *  over the pipe, so the window needs no approver link and no passphrase for the pipe.
 *  <p>
 *  It keeps the one rule the pipe had for a window: until a passphrase typed in this app has been accepted, only OPEN
 *  verbs run (and the verbs that carry the passphrase themselves). A program that clicks the window while the vault was
 *  opened elsewhere gets nothing until the person has typed the passphrase here; {@code vault status} says
 *  {@code trusted: false}, which shows the "let this window in" screen. {@code leases clear} ends the trust again.
 *  <p>
 *  It is for UI code only. Nothing a remote caller controls reaches it: a cli, an agent or a shell in a hosted
 *  session talks to the pipe, where NodeGate decides, and a hosted shell is a child of this process but never this
 *  process. A node call on the FX thread would freeze every tab at once (an approval prompt waits on that thread
 *  too), so it is refused. */
public final class InProcessNode implements NodeLink {

    static final String FX_THREAD = "JavaFX Application Thread";
    /** The verbs that check a passphrase themselves; one accepted proves the person is at this window. */
    static final Set<String> CHECKED = Set.of("unlock", "vault", "contact", "approvals");

    final NodeService service;

    public InProcessNode(NodeService service) {
        this.service = service;
    }

    /** Trust follows a passphrase the vault verified, not a verb that merely did not throw (review N2): a verb that ignores
     *  the passphrase it was handed proves nothing. {@code unlock} already checked it. */
    void proveAndTrust(String verb, Map<String, Object> args) {
        try {
            if (!verb.equals("unlock"))
                service.dispatch("vault", Wire.request("vault", Map.of("do", "verify", "passphrase", args.get("passphrase"))).get("args"));
            service.trustOwnProcess();
        } catch (RuntimeException notTheRightPassphrase) {
            // the verb ran, the person is not let in
        }
    }

    static boolean onFxThread() {
        return FX_THREAD.equals(Thread.currentThread().getName());
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        if (onFxThread()) throw new IllegalStateException("a node call must not run on the FX thread: " + verb);
        var a = Wire.request(verb, args).get("args");
        var typed = CHECKED.contains(verb) && !Wire.str(a, "passphrase", "").isEmpty();
        if (VerbClass.of(verb, a) != VerbClass.OPEN && !typed && !service.ownProcessTrusted() && !service.noVaultYet())
            throw new NodeException("this window is not let in yet: type your passphrase here once", "passphrase");
        var result = service.dispatch(verb, a);
        if (typed) proveAndTrust(verb, args);
        if (verb.equals("vault") && result instanceof ObjectNode o) o.put("trusted", service.ownProcessTrusted());
        return result;
    }
}
