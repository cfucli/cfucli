package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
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

    /** Whether this system tells a key pressed on its own keyboard from one a program sent (leasegate 0.5 PhysicalInput:
     *  Windows and macOS). Elsewhere (X11's XTest looks like the keyboard) an agent's request for recorded content or for
     *  everything keeps the passphrase (re-audit 1, "Before release"). */
    static final boolean KEYS_PROVE_A_PERSON = Stream.of("windows", "mac").anyMatch(System.getProperty("os.name", "").toLowerCase()::contains);

    final CfuRules rules = new CfuRules();
    final LeaseEngine<CfuScope> engine;
    final TrustedWindows windows = new TrustedWindows();
    final SpawnedWindows spawned = new SpawnedWindows();
    final Supplier<VaultState> vaultState;
    final Consumer<char[]> prove;
    /** The main window over its connection; the window in this process, if any, when none is connected. */
    volatile Approver approver, local;

    NodeGate(Supplier<VaultState> vaultState, Consumer<char[]> prove) {
        this.vaultState = vaultState;
        this.prove = prove;
        this.engine = new LeaseEngine<>(rules, r -> ask(a -> a.attest(r)).filter(d -> d.anchor() == null || PassphraseLease.notAboveAgent(r.chain(), d.anchor().pid())),
                noKeyedApps(rules));
        engine.trustApproval(r -> ask(a -> a.trust(r)));
    }

    /** cfucli has no keyed apps (keyedMaxMinutes is 0 and nothing calls LeaseEngine.keyed), so the store the engine needs
     *  reads a file nobody can have written: run/keyed-apps.json was plain JSON any program could write, and a corrupt one
     *  stopped the node from starting (audit L2). */
    static KeyedAppStore<CfuScope> noKeyedApps(CfuRules rules) {
        try {
            var dir = Files.createTempDirectory("cfucli-keyed");
            var store = new KeyedAppStore<>(dir.resolve("none.json"), rules);
            Files.deleteIfExists(dir);
            return store;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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

    /** A lease of this node, or one another node of this home gave, that covers this call: the same program (or a trust),
     *  its anchor in the caller's chain and not above an AI agent there (PassphraseLease.notAboveAgent), a wide enough
     *  tier. Each grant is looked at, not only the first that matches the program. */
    boolean covered(PeerIdentity peer, List<ProcessTree.RawLink> raw, VerbClass tier) {
        var chain = ProcessTree.snapshot().decorate(raw);
        var want = new CfuScope(tier, null, null);
        if (engine.activeGrants().stream().anyMatch(g -> g.coversClient(peer.imagePath()) && g.anchorStillPresent(chain)
                && g.scope().covers(want) && PassphraseLease.notAboveAgent(chain, g.anchorPid()))) return true;
        return node != null && SharedLeases.covering(vault.get(), peer, raw, tier)
                .filter(g -> PassphraseLease.notAboveAgent(chain, g.path("anchorPid").asLong())).isPresent();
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

    /** When each trusted window last proved the passphrase to this node ({@code vault verify}): the approval window's
     *  passphrase prompt does that, so an approval the node marked "passphrase" counts only with such a proof (N4). */
    final Map<Long, Instant> proved = new ConcurrentHashMap<>();

    /** When the approver in this process last had a passphrase verified (FxApprover.inProcess calls {@link #localProved}). */
    volatile Instant localProof;

    public void localProved() {
        localProof = Instant.now();
    }

    boolean localProofSince(Instant since) {
        var at = localProof;
        return at != null && !at.isBefore(since);
    }

    void proved(PeerIdentity p) {
        if (windows.covers(p)) proved.put(p.pid(), Instant.now());
    }

    boolean provedSince(PeerIdentity p, Instant since) {
        var at = proved.get(p.pid());
        return at != null && !at.isBefore(since) && windows.covers(p);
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
        // N7: in a JVM that will not open the vault (an agent or injected options), no approval window and no passphrase prompt
        // is raised: a person who thinks the vault is merely locked would type the passphrase into it
        var refusal = AgentRefusal.reason();
        if (refusal != null) return new Refuse(AGENT, refusal);
        var raw = rawChain.get();
        var detail = "cfucli " + verb;
        sync();
        if (covered(peer, raw, tier)) return ALLOW;
        var pass = Wire.str(lease, "passphrase", Wire.str(args, "passphrase", null));
        if (pass != null) return byPassphrase(peer, raw, detail, pass.toCharArray(), Wire.bool(lease, "window", false));
        if (Wire.bool(lease, "force", false)) return new Refuse(PASSPHRASE, "the passphrase was asked for instead of the window");
        if (current() == null) return new Refuse(PASSPHRASE, "no cfucli window is open to approve this");
        waiting.run();
        var agent = PassphraseLease.agentHop(ProcessTree.snapshot().decorate(raw));
        if (agent > 0) detail += ", from an AI agent (" + raw.get(agent).imagePath().replaceAll(".*[\\\\/]", "")
                + "): held by the agent, whichever row above it is chosen";
        // Approvals are short (CfuRules: 4 h for status and lists, 30 minutes for the rest). An AI agent's request for
        // recorded content or for everything is approved with the passphrase as well as F2, since a program can press F2
        // (audit H2; user, PRP 001B), until cfucli knows that a person is at the machine.
        return asked(peer, raw, new CfuScope(tier, detail, null, PassphraseLease.agentAbove(raw) && tier != VerbClass.READ && !KEYS_PROVE_A_PERSON));
    }

    /** The human in the window, asked directly rather than through LeaseEngine.attest: that one first takes any grant
     *  that matches, including one anchored above an AI agent, which must not count for it (M3). An answer anchored
     *  above an agent is narrowed to the agent (0.8.8): it is held by the agent and ends when the agent exits, never
     *  more than the person chose and never dropped. Every answer goes to the approvals log, and a refusal says why. */
    Verdict asked(PeerIdentity peer, List<ProcessTree.RawLink> raw, CfuScope scope) {
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(raw);
        var asked = scope.tier() + (scope.passphrase() ? " (passphrase)" : "") + " " + scope.detail() + "; chain " + ApprovalLog.chain(chain);
        var approver = current();
        if (approver == null) return refuse(asked, "no cfucli window is open to approve this");
        var question = Instant.now();
        var request = new Approval.Request<>(Approval.Kind.ATTESTED, peer, chain, tree, scope, scope.detail(), null, null);
        var d = approver.attest(request);
        if (d.isEmpty()) return refuse(asked, Objects.requireNonNullElse(approver.refusal(), "refused in the cfucli window"));
        var chosen = d.get().anchor();
        var hop = chosen == null ? -1 : IntStream.range(0, chain.size()).filter(i -> chain.get(i).pid() == chosen.pid()).findFirst().orElse(-1);
        if (hop < 0 || chosen.startInstant().isEmpty()) return refuse(asked, "the window's answer named no process of the caller's to hold it");
        // The checks a window over the pipe gets from RemoteApprover, for the one in this process too (review L6): the anchor is this
        // user's, may be anchored at all, and a request marked "passphrase" is taken only after the passphrase was proved since the question.
        if (!PassphraseLease.mine(chosen)) return refuse(asked, "the process chosen as the anchor, " + chosen.imageName() + ", is not this user's");
        var cap = RemoteApprover.anchorCap(request, hop, rules);
        if (cap <= 0) return refuse(asked, "no approval can be anchored at " + chosen.imageName());
        if (scope.passphrase() && approver == local && approver != this.approver && !localProofSince(question))
            return refuse(asked, "the window approved without the passphrase this request needs");
        var agent = PassphraseLease.agentHop(chain);
        var anchor = agent > 0 && hop > agent ? chain.get(agent) : chosen;
        var minutes = Math.clamp(d.get().durationMinutes(), 1, Math.min(cap, CfuRules.longest(scope.tier())));
        engine.grant(peer.imagePath(), anchor, minutes, rules.stored(scope));
        ApprovalLog.line("approved " + asked + "; chosen " + ApprovalLog.node(chosen) + (anchor == chosen ? ""
                : ", above the AI agent, so held by " + ApprovalLog.node(anchor)) + ", " + minutes + " min");
        publish();
        return ALLOW;
    }

    static Verdict refuse(String asked, String why) {
        ApprovalLog.line("refused " + asked + "; " + why);
        return new Refuse(NOT_APPROVED, "not approved: " + why);
    }

    Verdict byPassphrase(PeerIdentity peer, List<ProcessTree.RawLink> raw, String detail, char[] pass, boolean window) {
        try {
            prove.accept(pass);
        } catch (SecurityException | IllegalStateException e) {
            ApprovalLog.line("refused " + detail + " by passphrase, " + ApprovalLog.node(peer.pid(), peer.imagePath()) + "; " + e.getMessage());
            return new Refuse(WRONG, e.getMessage());
        } finally {
            Arrays.fill(pass, '\0');
        }
        if (window) windows.add(peer);
        else {
            PassphraseLease.grant(engine, rules, peer, raw, detail + " (passphrase)");
            publish();
        }
        ApprovalLog.line("approved " + detail + " by passphrase, " + (window ? "a window let in: " : "for ")
                + ApprovalLog.node(peer.pid(), peer.imagePath()));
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
