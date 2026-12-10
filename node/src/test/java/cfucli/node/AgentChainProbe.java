package cfucli.node;

import module java.base;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;

/** Run as the cfucli of an AI agent's shell, for AgentChainTest: prints the rows leasegate's approval window would
 *  offer for its own process chain (category, cap, selectable), the row it would preselect, cfucli's agent hop and
 *  proof, and, for each row a window might answer with, what the node grants. */
public final class AgentChainProbe {

    public static void main(String[] args) {
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        var raw = ProcessTree.rawChain(me.pid());
        var tree = ProcessTree.snapshot();
        var chain = tree.decorate(raw);
        var rules = new CfuRules();
        var scope = new CfuScope(VerbClass.FULL, "cfucli connect", null);
        var last = Math.min(chain.size() - 1, 6);
        for (var hop = 1; hop <= last; hop++) {
            var n = chain.get(hop);
            var category = CategoryClassifier.classify(n, hop, chain.size(), tree);
            var cap = DurationCaps.compute(category, Hops.effective(chain, hop), n.descendantCount(), scope, rules).minutes();
            var selectable = category != AnchorCategory.SESSION_ROOT && category != AnchorCategory.TERMINAL_HOST && cap > 0;
            System.out.println("row " + hop + " " + n.imageName() + " " + category + " " + cap + " " + selectable);
        }
        System.out.println("suggested " + AnchorSuggestion.suggest(chain, tree, scope, rules));
        System.out.println("agent " + PassphraseLease.agentHop(chain));
        System.out.println("proof " + rules.proof(new CfuScope(VerbClass.FULL, "x", null,
                PassphraseLease.agentAbove(raw) && !NodeGate.KEYS_PROVE_A_PERSON), 30));
        for (var hop = 1; hop <= last; hop++) {
            var answer = hop;
            var gate = new NodeGate(() -> VaultState.PRESENT, p -> {});
            gate.approver(new Approver() {
                public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                    return Optional.of(new Approval.Decision<>(r.chain().get(answer), 30, 30, r.requested()));
                }

                public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                    return Optional.empty();
                }
            });
            var v = gate.admit(me, () -> raw, "connect", Wire.request("connect", Map.of()).get("args"), null, () -> {});
            var held = gate.engine.activeGrants().stream().findFirst()
                    .map(g -> IntStream.range(0, chain.size()).filter(i -> chain.get(i).pid() == g.anchorPid()).findFirst().orElse(-1)).orElse(-1);
            System.out.println("f2 " + hop + " " + (v instanceof Verdict.Refuse r ? r.code() : "allowed") + " " + held);
        }
        System.exit(0);
    }

    private AgentChainProbe() {}
}
