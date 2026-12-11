package cfucli.node;

import java.time.Duration;

/** Asked once per viewer arrival, on the host. The headless implementation treats starting the
 *  host and reading the one-time password to someone as the consent - which it is, since a fresh
 *  password is generated per session and nobody joins without it. The window supplies a real
 *  prompt on top of that.
 *  <p>
 *  There is deliberately no always-accept mode: a channel that opens itself is a backdoor whoever
 *  wrote it. The interface exists so that decision stays in one place if it is ever revisited. */
public interface ConsentGate {

    boolean allow(String sessionId, String detail);

    /** A contact's knock: a window also offers a lease or a standing yes. Without one, this visit
     *  only, as {@link #allow} answers. */
    default Grant decide(String contact, String detail) {
        return allow("", detail) ? Grant.ONCE : Grant.DENY;
    }

    /** {@code unverified}: a contact pinned on a first meeting and never compared (audit N3); a window says so and offers
     *  this visit only. */
    default Grant decide(String contact, String detail, boolean unverified) {
        return decide(contact, detail);
    }

    /** {@code limit}: the visitor stops waiting then, so the question closes then too (D13). */
    default Grant decide(String contact, String detail, boolean unverified, Duration limit) {
        return decide(contact, detail, unverified);
    }

    /** The far side asks to record this screen: asked every time, yes or no, in a window. Without one nobody can be
     *  asked, and nothing is recorded. */
    default RecordConsent record(String who, String detail) {
        return RecordConsent.NOBODY;
    }

    /** A program or script arrives on this machine from the far end: asked every time, a specific yes by hand, even in a leased visit.
     *  Nobody to ask means no (the password is consent to a session, not to a program). */
    default boolean allowProgram(String sessionId, String detail) {
        return false;
    }

    ConsentGate PASSWORD_IS_CONSENT = (sessionId, detail) -> true;

    ConsentGate DENY = (sessionId, detail) -> false;
}
