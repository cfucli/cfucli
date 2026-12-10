package cfucli.node;

import module java.base;
import leasegate.core.LeaseEngine;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** The lease a caller earns by typing the passphrase in its own terminal, when no window is there
 *  to approve (or the window was skipped on purpose). Nobody picks an anchor, so the choice is the
 *  one leasegate's window would suggest: an AI agent in the chain, with everything it starts;
 *  otherwise the suggested ancestor, at its own cap. Either way no longer than any approval of
 *  everything may last (CfuRules: 30 minutes). With no anchor worth holding, only this one call
 *  goes through. */
final class PassphraseLease {

    static void grant(LeaseEngine<CfuScope> engine, CfuRules rules, PeerIdentity peer, List<ProcessTree.RawLink> raw, String detail) {
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(raw);
        var scope = CfuScope.full(detail, null);
        var agent = agentHop(chain);
        if (agent > 0) {
            engine.grant(null, chain.get(agent), CfuRules.longest(VerbClass.FULL), scope);
            return;
        }
        var hop = AnchorSuggestion.suggest(chain, tree, scope, rules);
        if (hop < 1 || chain.get(hop).startInstant().isEmpty() || !mine(chain.get(hop))) return;
        var n = chain.get(hop);
        var cap = DurationCaps.compute(CategoryClassifier.classify(n, hop, chain.size(), tree), Hops.effective(chain, hop),
                n.descendantCount(), scope, rules).minutes();
        if (cap > 0) engine.grant(peer.imagePath(), n, Math.min(cap, CfuRules.longest(VerbClass.FULL)), scope);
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
            if (isAgent(chain.get(hop)) && chain.get(hop).startInstant().isPresent()) return hop;
        return -1;
    }

    /** leasegate's agents, and Claude Code still running after it updated itself: its updater renames the running
     *  program to claude.exe.old.<time>.<pid> (seen 2026-12-10), which leasegate's list does not name. */
    static boolean isAgent(AncestryNode n) {
        return KnownPrograms.isAgent(n) || n.imageName().toLowerCase(Locale.ROOT).startsWith("claude.exe.old.");
    }

    static List<AncestryNode> nodes(List<ProcessTree.RawLink> raw) {
        return raw.stream().map(l -> new AncestryNode(l.pid(), l.imagePath(), l.startInstant(), 0)).toList();
    }

    static boolean agentAbove(List<ProcessTree.RawLink> raw) {
        return agentHop(nodes(raw)) > 0;
    }

    /** Audit M3: an approval anchored above an AI agent in the caller's chain does not cover it (a terminal's approval
     *  does not reach an agent started later in that tab), and none is given anchored there. True when the process
     *  {@code anchorPid} is the nearest agent, or below it, or there is no agent. */
    static boolean notAboveAgent(List<AncestryNode> chain, long anchorPid) {
        var agent = agentHop(chain);
        if (agent < 1) return true;
        for (var hop = 0; hop <= agent; hop++) if (chain.get(hop).pid() == anchorPid) return true;
        return false;
    }

    private PassphraseLease() {}
}
