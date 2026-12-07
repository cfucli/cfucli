package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Home;
import leasegate.core.*;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import static cfucli.node.Verdict.*;

/** Who may make this node do what (PRP 000W). The caller is named by the kernel; its words count
 *  for nothing. OPEN verbs pass; a trusted window passes; a lease that covers the call passes;
 *  otherwise a window asks the human (F2), or, with no window or when the caller insists, the
 *  caller proves the passphrase from its own terminal. Before any vault exists there is no
 *  passphrase to prove, and the node answers as it did before leases. */
public final class NodeGate {

    final CfuRules rules = new CfuRules();
    final LeaseEngine<CfuScope> engine;
    final TrustedWindows windows = new TrustedWindows();
    final BooleanSupplier vaultExists;
    final Consumer<char[]> prove;
    /** The main window over its connection; the window in this process, if any, when none is connected. */
    volatile Approver approver, local;

    NodeGate(BooleanSupplier vaultExists, Consumer<char[]> prove) {
        this.vaultExists = vaultExists;
        this.prove = prove;
        this.engine = new LeaseEngine<>(rules, r -> ask(a -> a.attest(r)),
                new KeyedAppStore<>(Home.subdir("run").resolve("keyed-apps.json"), rules));
        engine.trustApproval(r -> ask(a -> a.trust(r)));
    }

    public void approver(Approver a) {
        approver = a;
    }

    /** The window hosting this node in the same process. */
    /** The main window approving for this node from its own process, if one is linked. */
    Approver linked() {
        return approver;
    }

    public void localApprover(Approver a) {
        local = a;
    }

    Approver current() {
        var a = approver;
        return a != null ? a : local;
    }

    /** The window that held this connection is gone: no approver, unless another took its place. */
    void dropApprover(Approver a) {
        if (approver == a) approver = null;
    }

    public boolean hasApprover() {
        return current() != null;
    }

    <T> Optional<T> ask(Function<Approver, Optional<T>> f) {
        var a = current();
        return a == null ? Optional.empty() : f.apply(a);
    }

    public boolean trustedWindow(PeerIdentity p) {
        return windows.covers(p);
    }

    /** {@code waiting} runs once, just before the call blocks on a human, so the client can say so. */
    public Verdict admit(PeerIdentity peer, Supplier<List<ProcessTree.RawLink>> rawChain, String verb, JsonNode args,
                         JsonNode lease, Runnable waiting) {
        var tier = VerbClass.of(verb, args);
        if (tier == VerbClass.OPEN || windows.covers(peer) || !vaultExists.getAsBoolean()) return ALLOW;
        var raw = rawChain.get();
        var detail = "cfucli " + verb;
        if (engine.existing(peer, raw, new CfuScope(tier, detail, null)).isPresent()) return ALLOW;
        var pass = Wire.str(lease, "passphrase", Wire.str(args, "passphrase", null));
        if (pass != null) return byPassphrase(peer, raw, detail, pass.toCharArray(), Wire.bool(lease, "window", false));
        if (current() == null) return new Refuse(PASSPHRASE, "no cfucli window is open to approve this");
        if (Wire.bool(lease, "force", false)) return new Refuse(PASSPHRASE, "the passphrase was asked for instead of the window");
        waiting.run();
        var out = PassphraseLease.agentAbove(raw)
                ? engine.trust(peer, raw, CfuScope.full(detail, PassphraseLease.AGENT_MINUTES), detail, null)
                : engine.attest(peer, raw, new CfuScope(tier, detail, null), detail);
        return switch (out) {
            case Outcome.Allowed<?> ok -> ALLOW;
            case Outcome.Refused<?> r -> new Refuse(NOT_APPROVED, "not approved in the cfucli window: " + r.error());
        };
    }

    Verdict byPassphrase(PeerIdentity peer, List<ProcessTree.RawLink> raw, String detail, char[] pass, boolean window) {
        try {
            prove.accept(pass);
        } catch (SecurityException | IllegalStateException e) {
            return new Refuse(WRONG, e.getMessage());
        } finally {
            Arrays.fill(pass, '\0');
        }
        if (window) windows.add(peer);
        else PassphraseLease.grant(engine, rules, peer, raw, detail + " (passphrase)");
        return ALLOW;
    }

    /** Whoever unlocked the node with the passphrase has proved it: a window is trusted from then on,
     *  anything else gets the same lease the passphrase would have given it. */
    void unlockedBy(PeerIdentity peer, List<ProcessTree.RawLink> raw, boolean window) {
        if (window) windows.add(peer);
        else PassphraseLease.grant(engine, rules, peer, raw, "cfucli unlock (passphrase)");
    }

    /** Ends every lease and window trust: the next call asks again. */
    public void revokeAll() {
        engine.revokeAllNow();
        windows.clear();
    }

    JsonNode op(JsonNode a) {
        switch (Wire.str(a, "do", "list")) {
            case "revoke" -> engine.revokeGrant(Wire.str(a, "id", ""));
            case "clear" -> revokeAll();
            default -> {}
        }
        return Leases.list(engine, windows, current() != null);
    }
}
