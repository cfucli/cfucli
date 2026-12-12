package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** One live session of a node: a shell this machine hosts, or a session it joined. A node holds any number of them
 *  (PRP 001C phase 3a); everything that belongs to one session and not to the node as a whole lives here. */
final class SessionSlot {

    final String id;
    /** What a script calls it ({@code --node work} on an older command line, or a {@code label} argument); null when nobody named it. */
    final String label;
    /** Exactly one of {@code host} and {@code viewer} is set. */
    final HostSession host;
    final ViewerSession viewer;
    /** The relay a viewer joined over, closed with the session unless it is the node's own. */
    final TransportChoice viewerTransport;
    /** The public key of the contact a hosted session was opened for, when it was a knock. */
    volatile String contact;

    private SessionSlot(String id, String label, HostSession host, ViewerSession viewer, TransportChoice viewerTransport, String contact) {
        this.id = id;
        this.label = label == null || label.isBlank() ? null : label.trim();
        this.host = host;
        this.viewer = viewer;
        this.viewerTransport = viewerTransport;
        this.contact = contact;
    }

    static SessionSlot hosting(HostSession host, String label, String contact) {
        return new SessionSlot(host.sessionId(), label, host, null, null, contact);
    }

    static SessionSlot viewing(ViewerSession viewer, TransportChoice transport, String label) {
        return new SessionSlot(viewer.sessionId(), label, null, viewer, transport, null);
    }

    String role() {
        return host != null ? "host" : "viewer";
    }

    /** The id, how a person reads it out, and the label, for a message that points at this session. */
    String describe() {
        return id + "  " + role() + (label == null ? "" : "  " + label);
    }

    /** Whether {@code ref} names this session: its id as typed or read out, or its label. */
    boolean matches(String ref) {
        if (ref == null || ref.isBlank()) return false;
        if (label != null && label.equalsIgnoreCase(ref.trim())) return true;
        var n = Ids.normalise(ref);
        return n != null && n.equals(id);
    }
}
