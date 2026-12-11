package cfucli.node;

import module java.base;
import leasegate.core.access.*;

/** Whoever can put an approval in front of the human: the window hosting this node in the same
 *  process, or the main window over its own connection. Empty means refused or not answered. */
public interface Approver {

    Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r);

    Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r);

    /** Why the last {@link #attest} on this thread came back empty, in words for the person; null when unknown. */
    default String refusal() {
        return null;
    }

    /** A contact knocking on a node that has no window of its own. */
    default Grant knock(String contact, String detail) {
        return Grant.DENY;
    }

    /** {@code unverified}: pinned on a first meeting and never compared (audit N3); this visit only is offered. */
    default Grant knock(String contact, String detail, boolean unverified) {
        return knock(contact, detail);
    }

    /** {@code limit}: the visitor stops waiting then, so the question closes then too (D13). */
    default Grant knock(String contact, String detail, boolean unverified, Duration limit) {
        return knock(contact, detail, unverified);
    }

    /** A viewer holding the one-time password is joining a session this node hosts for the cli (D14): yes only when the
     *  person said so; no, or nobody answering, refuses. */
    default boolean allow(String sessionId, String detail) {
        return false;
    }

    /** The far side of a session asks to record this screen (audit M5). */
    default RecordConsent record(String who, String detail) {
        return RecordConsent.NOBODY;
    }

    /** The far side puts a program or script on this machine (Programs): yes only when the person said so, by hand. */
    default boolean allowProgram(String sessionId, String detail) {
        return false;
    }
}
