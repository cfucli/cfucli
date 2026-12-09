package cfucli.node;

import module java.base;
import leasegate.core.LeaseEngine;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** The lease a caller earns by typing the passphrase in its own terminal, when no window is there
 *  to approve (or the window was skipped on purpose). Nobody picks an anchor, so the choice is the
 *  one leasegate's window would suggest: an AI agent in the chain is trusted for AGENT_MINUTES with
 *  everything it starts; otherwise the suggested ancestor, at its own cap. With no anchor worth
 *  holding, only this one call goes through. */
final class PassphraseLease {

    static final int AGENT_MINUTES = 8 * 60;

    /** What the trust window offers first for an agent: a day. The human still picks, with the passphrase, and the trust
     *  ends when that agent process exits; 8 hours asked again in the middle of a long agent session (2026-12-09). */
    static final int AGENT_TRUST_OFFER = 24 * 60;

    static void grant(LeaseEngine<CfuScope> engine, CfuRules rules, PeerIdentity peer, List<ProcessTree.RawLink> raw, String detail) {
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(raw);
        var scope = CfuScope.full(detail, null);
        var agent = agentHop(chain);
        if (agent > 0) {
            engine.grant(null, chain.get(agent), AGENT_MINUTES, scope);
            return;
        }
        var hop = AnchorSuggestion.suggest(chain, tree, scope, rules);
        if (hop < 1 || chain.get(hop).startInstant().isEmpty() || !mine(chain.get(hop))) return;
        var n = chain.get(hop);
        var cap = DurationCaps.compute(CategoryClassifier.classify(n, hop, chain.size(), tree), Hops.effective(chain, hop),
                n.descendantCount(), scope, rules).minutes();
        if (cap > 0) engine.grant(peer.imagePath(), n, Math.min(cap, AGENT_MINUTES), scope);
    }

    /** Only a process of this user, whose program can be read, may hold an automatic lease. Measured
     *  2026-12-06 in WSL: leasegate suggested pid 2, the root-owned /init above every command any
     *  wsl.exe starts, which would have let every java started that way in for half an hour.
     *  leasegate's list of session roots names no Linux ones yet (leasegate PRP 0014). */
    static boolean mine(AncestryNode n) {
        if (n.imagePath().equals("(unknown)")) return false;
        var me = ProcessHandle.current().info().user();
        var owner = ProcessHandle.of(n.pid()).flatMap(h -> h.info().user());
        return me.isPresent() && owner.isPresent() && me.get().equalsIgnoreCase(owner.get());
    }

    /** The nearest AI agent above the caller whose start time is known, or -1. */
    static int agentHop(List<AncestryNode> chain) {
        for (var hop = 1; hop < chain.size(); hop++)
            if (KnownPrograms.isAgent(chain.get(hop)) && chain.get(hop).startInstant().isPresent()) return hop;
        return -1;
    }

    static boolean agentAbove(List<ProcessTree.RawLink> raw) {
        return agentHop(raw.stream().map(l -> new AncestryNode(l.pid(), l.imagePath(), l.startInstant(), 0)).toList()) > 0;
    }

    private PassphraseLease() {}
}
