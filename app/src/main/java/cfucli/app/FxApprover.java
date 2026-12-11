package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.node.Grant;
import leasegate.core.access.*;
import leasegate.frame.Brand;
import leasegate.frame.GateIcons;
import leasegate.ui.FxApproval;
import leasegate.ui.FxTrust;

/** leasegate's own approval window (the anchor in the process chain, the duration, keys ignored at
 *  first, F2 approves, Esc refuses) and its trust window for an AI agent (hours, with the
 *  passphrase), in cfucli's colours. Used by a window that hosts its node in-process, and by the
 *  main window for the node it approves for. {@code passphrase} checks a typed passphrase
 *  against the node's vault. */
public final class FxApprover implements Approver {

    public static final Brand BRAND = new Brand("cfucli", "#B72A22", new GateIcons(FxApprover.class, "cfucli-gate"));

    final FxApproval<CfuScope> approval;
    final FxTrust<CfuScope> trust;

    /** {@code who}: the node the passphrase is checked against; every approval window of this process shares one
     *  presence (CfuPresence). */
    public FxApprover(String who, Predicate<String> passphrase) {
        var rules = new CfuRules();
        var gate = CfuPresence.checkedBy(who, passphrase);
        approval = new FxApproval<>(gate, rules, BRAND);
        trust = new FxTrust<>(gate, rules, BRAND);
    }

    @Override public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
        return approval.decide(r);
    }

    /** The window offers the length the person chose last time (settings.toml trustMinutes) instead of always the same
     *  one; its own cap still applies, and what they choose now is remembered for next time. Falls back to what the
     *  request already suggested when nothing was chosen yet. */
    @Override public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
        var last = cfucli.relay.SettingsStore.load().trustMinutes();
        var asked = last == null || last <= 0 ? r : new TrustApproval.Request<>(r.client(), r.target(),
                new CfuScope(r.requested().tier(), r.requested().detail(), last, r.requested().passphrase()), r.app());
        var d = trust.decide(asked);
        d.ifPresent(x -> {
            if (x.minutes() > 0) cfucli.relay.SettingsStore.update(s -> s.trustMinutes(x.minutes()));
        });
        return d;
    }

    @Override public Grant knock(String contact, String detail) {
        return knock(contact, detail, false);
    }

    @Override public Grant knock(String contact, String detail, boolean unverified) {
        return new FxConsentGate(() -> null).decide(contact, detail, unverified);
    }

    @Override public Grant knock(String contact, String detail, boolean unverified, java.time.Duration limit) {
        return new FxConsentGate(() -> null).decide(contact, detail, unverified, limit);
    }

    /** "Someone is joining": keys and clicks by hand, the passphrase too where keys prove nothing; silence refuses. */
    @Override public boolean allow(String sessionId, String detail) {
        return new FxConsentGate(() -> null).allow(sessionId, detail);
    }

    @Override public RecordConsent record(String who, String detail) {
        return RecordPrompt.ask(null, who, detail);
    }

    /** For a node in this same process: the passphrase checked against its open vault. */
    public static FxApprover inProcess(NodeService service) {
        return new FxApprover("in-process " + service.nodeName(), p -> {
            try {
                service.dispatch("vault", Wire.request("vault", Map.of("do", "verify", "passphrase", p)).get("args"));
                service.gate().localProved();
                AppNode.proved(service);
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        });
    }
}
