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
 *  caller proves the passphrase from its own terminal. Before any vault was ever made there is no
 *  passphrase to prove, and the node answers as it did before leases; a vault that went missing
 *  later lets nothing in ({@link VaultState}). */
public final class NodeGate {

    static final String NO_VAULT_TEXT = "there is no vault any more (it was reset or removed): nothing is let in until a new"
            + " passphrase is chosen, with cfucli unlock or in the cfucli window";

    final CfuRules rules = new CfuRules();
    final LeaseEngine<CfuScope> engine;
    final TrustedWindows windows = new TrustedWindows();
    final SpawnSecrets spawns = new SpawnSecrets();
    final Supplier<VaultState> vaultState;
    final Consumer<char[]> prove;
    /** The main window over its connection; the window in this process, if any, when none is connected. */
    volatile Approver approver, local;

    NodeGate(Supplier<VaultState> vaultState, Consumer<char[]> prove) {
        this.vaultState = vaultState;
        this.prove = prove;
        this.engine = new LeaseEngine<>(rules, r -> ask(a -> a.attest(r)),
                new KeyedAppStore<>(Home.subdir("run").resolve("keyed-apps.json"), rules));
        engine.trustApproval(r -> ask(a -> a.trust(r)));
    }

    /** This node's name and its open vault, so its leases count in every node of this home (SharedLeases). */
    volatile String node;
    volatile Supplier<cfucli.relay.Vault> vault = () -> null;

    void share(String node, Supplier<cfucli.relay.Vault> vault) {
        this.node = node;
        this.vault = vault;
    }

    /** The epoch this node last saw in a valid shared state; null before it saw one, or after the state went missing. */
    volatile Long epochSeen;

    void publish() {
        if (node == null) return;
        sync();
        SharedLeases.publish(node, engine, vault.get()).ifPresent(e -> epochSeen = e);
    }

    /** What another node took back ends here too: a clear (a new epoch) ends this node's leases, a withdrawal its one.
     *  A shared state that was valid and is now missing or invalid (deleted, corrupted, an older copy put back) ends
     *  them as well: it fails closed. */
    void sync() {
        var v = vault.get();
        if (node == null || v == null) return;
        var epoch = SharedLeases.epoch(v);
        if (epochSeen != null && (epoch.isEmpty() || epoch.getAsLong() != epochSeen)) engine.revokeAllNow();
        epochSeen = epoch.isPresent() ? epoch.getAsLong() : null;
        SharedLeases.revoked(v).forEach(engine::revokeGrant);
    }

    boolean sharedCovers(PeerIdentity peer, List<ProcessTree.RawLink> raw, VerbClass tier) {
        return node != null && SharedLeases.covering(vault.get(), peer, raw, tier).isPresent();
    }

    /** {@code cfucli leases} prints the first 8 characters of an id; those are enough to withdraw it. */
    String fullId(String given) {
        var ids = new HashSet<String>();
        engine.activeGrants().forEach(g -> ids.add(g.id()));
        SharedLeases.live(vault.get()).forEach(e -> ids.add(e.getValue().path("id").asText()));
        var hits = ids.stream().filter(i -> !given.isEmpty() && i.startsWith(given)).toList();
        return hits.size() == 1 ? hits.getFirst() : given;
    }

    /** Leases other nodes of this home gave (or this node in an earlier run), which count here too. */
    List<Map.Entry<String, JsonNode>> sharedOnly() {
        if (node == null) return List.of();
        var mine = engine.activeGrants().stream().map(g -> g.id()).collect(Collectors.toSet());
        return SharedLeases.live(vault.get()).stream().filter(e -> !mine.contains(e.getValue().path("id").asText())).toList();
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
        if (tier == VerbClass.OPEN || windows.covers(peer)) return ALLOW;
        switch (vaultState.get()) {
            case NONE_YET -> { return ALLOW; }
            case GONE -> { return new Refuse(NO_VAULT, NO_VAULT_TEXT); }
            case PRESENT -> {}
        }
        var raw = rawChain.get();
        var detail = "cfucli " + verb;
        sync();
        if (engine.existing(peer, raw, new CfuScope(tier, detail, null)).isPresent() || sharedCovers(peer, raw, tier)) return ALLOW;
        var pass = Wire.str(lease, "passphrase", Wire.str(args, "passphrase", null));
        if (pass != null) return byPassphrase(peer, raw, detail, pass.toCharArray(), Wire.bool(lease, "window", false));
        if (Wire.bool(lease, "force", false)) return new Refuse(PASSPHRASE, "the passphrase was asked for instead of the window");
        if (current() == null) return new Refuse(PASSPHRASE, "no cfucli window is open to approve this");
        waiting.run();
        // An agent (user, 2026-12-09): approved in the open window with F2 alone, no passphrase (leasegate's approval
        // window and its 2 s guard, not the trust window that always asks it), for everything, a day offered, anchored at
        // the agent the window suggests; the approval ends when the agent exits.
        var out = engine.attest(peer, raw, PassphraseLease.agentAbove(raw)
                ? CfuScope.full(detail, PassphraseLease.AGENT_TRUST_OFFER) : new CfuScope(tier, detail, null), detail);
        return switch (out) {
            case Outcome.Allowed<?> ok -> {
                publish();
                yield ALLOW;
            }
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
        else {
            PassphraseLease.grant(engine, rules, peer, raw, detail + " (passphrase)");
            publish();
        }
        return ALLOW;
    }

    /** Whoever unlocked the node with the passphrase has proved it: a window is trusted from then on,
     *  anything else gets the same lease the passphrase would have given it. */
    void unlockedBy(PeerIdentity peer, List<ProcessTree.RawLink> raw, boolean window) {
        if (window) windows.add(peer);
        else {
            PassphraseLease.grant(engine, rules, peer, raw, "cfucli unlock (passphrase)");
            publish();
        }
    }

    /** Ends every lease, in every node of this home, and this node's window trust: the next call asks again. */
    public void revokeAll() {
        engine.revokeAllNow();
        windows.clear();
        SharedLeases.clearAll(vault.get());
        sync();
    }

    JsonNode op(JsonNode a) {
        sync();
        switch (Wire.str(a, "do", "list")) {
            case "revoke" -> {
                var id = fullId(Wire.str(a, "id", ""));
                engine.revokeGrant(id);
                SharedLeases.revoke(vault.get(), id);
                publish();
            }
            case "clear" -> revokeAll();
            default -> {}
        }
        return Leases.list(engine, windows, current() != null, sharedOnly());
    }
}
