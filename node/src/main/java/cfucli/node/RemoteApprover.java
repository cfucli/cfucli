package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import leasegate.core.access.*;
import leasegate.transport.FrameIo;

/** The main window, approving for this node over the connection it keeps open. The node sends each
 *  request, the window shows leasegate's window and answers. The answer is checked here before
 *  anything is granted: the anchor must be in the caller's chain, belong to this user and be
 *  selectable, and the minutes are cut to the node's own cap, so a window that misbehaves can never
 *  grant more than the human could have chosen. A request the node marked "passphrase" is taken only when this
 *  window proved the passphrase to the node after the question was put to it (re-audit 1, N4): an older window,
 *  which does not know the mark, cannot approve it on F2. */
final class RemoteApprover implements Approver {

    static final Duration LONGEST = NodeClient.APPROVAL_WAIT.plusMinutes(1);

    final FrameIo io;
    final CfuRules rules = new CfuRules();
    final AtomicLong ids = new AtomicLong();
    final Map<Long, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();

    /** Whether this window proved the passphrase to the node since the given moment. */
    final Predicate<Instant> provedSince;

    /** The window said it applies leasegate 0.5's proofs (presence, keys by hand). One that did not (older) is held to the
     *  passphrase for everything: the node, not the window, decides when it is needed. */
    final boolean knowsProofs;

    RemoteApprover(FrameIo io) {
        this(io, since -> false, true);
    }

    RemoteApprover(FrameIo io, Predicate<Instant> provedSince, boolean knowsProofs) {
        this.io = io;
        this.provedSince = provedSince;
        this.knowsProofs = knowsProofs;
    }

    @Override public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
        var id = ids.incrementAndGet();
        var asked = Instant.now();
        return ask(id, ApprovalWire.attest(id, r)).filter(a -> knowsProofs && !r.requested().passphrase() || provedSince.test(asked)).flatMap(a -> {
            var chain = r.chain();
            for (var hop = 0; hop < chain.size(); hop++) {
                var n = chain.get(hop);
                if (n.pid() != a.path("anchorPid").asLong() || !PassphraseLease.mine(n)) continue;
                var cap = DurationCaps.compute(CategoryClassifier.classify(n, hop, chain.size(), r.tree()),
                        Hops.effective(chain, hop), n.descendantCount(), r.requested(), rules).minutes();
                if (cap <= 0) return Optional.empty();
                var minutes = Math.clamp(a.path("minutes").asInt(0), 1, cap);
                return Optional.of(new Approval.Decision<>(n, minutes, cap, r.requested()));
            }
            return Optional.empty();
        });
    }

    @Override public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
        var id = ids.incrementAndGet();
        if (!PassphraseLease.mine(r.target())) return Optional.empty();
        return ask(id, ApprovalWire.trust(id, r)).map(a ->
                new TrustApproval.Decision<>(Math.clamp(a.path("minutes").asInt(0), 1, TrustApproval.MAX_MINUTES), r.requested()));
    }

    @Override public Grant knock(String contact, String detail) {
        return knock(contact, detail, false);
    }

    /** An older window does not read {@code unverified}; the node keeps nothing beyond this visit for such a contact anyway. */
    @Override public Grant knock(String contact, String detail, boolean unverified) {
        return knock(contact, detail, unverified, NodeKnocks.PROMPT);
    }

    /** {@code seconds}: an older window ignores it and keeps its own two minutes; the node then drops a late answer. */
    @Override public Grant knock(String contact, String detail, boolean unverified, Duration limit) {
        var id = ids.incrementAndGet();
        return ask(id, ApprovalWire.knock(id, contact, detail).put("unverified", unverified).put("seconds", Math.max(1, limit.toSeconds())))
                .map(ApprovalWire::grant).orElse(Grant.DENY);
    }

    /** A window that is gone, or older than this question, or a person who did not answer: no. */
    @Override public boolean allow(String sessionId, String detail) {
        var id = ids.incrementAndGet();
        return ask(id, ApprovalWire.allow(id, sessionId, detail)).isPresent();
    }

    /** A window that is gone, or older than this question, could not ask anybody. */
    @Override public RecordConsent record(String who, String detail) {
        var id = ids.incrementAndGet();
        return ask(id, ApprovalWire.record(id, who, detail)).map(a -> RecordConsent.of(a.path("said").asText())).orElse(RecordConsent.NOBODY);
    }

    /** The window's answer when it approved; empty when refused, not answered in time, or gone. */
    Optional<JsonNode> ask(long id, JsonNode request) {
        var answer = new CompletableFuture<JsonNode>();
        pending.put(id, answer);
        try {
            synchronized (io) {
                io.writeFrame(Wire.line(request));
            }
            var a = answer.get(LONGEST.toMillis(), TimeUnit.MILLISECONDS);
            return a != null && a.path("ok").asBoolean(false) ? Optional.of(a) : Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        } finally {
            pending.remove(id);
        }
    }

    /** Reads the window's answers until it goes; every request still open is then refused. */
    void run() {
        try {
            for (var line = io.readFrame(); line != null; line = io.readFrame()) {
                var a = Wire.parse(line);
                var waiting = pending.get(a.path("id").asLong());
                if (waiting != null) waiting.complete(a);
            }
        } catch (RuntimeException ignored) {
        } finally {
            pending.values().forEach(f -> f.complete(null));
        }
    }
}
