package cfucli.relay;

/** Never collapse these into an empty result. Telling "there is no such session" apart from
 *  "the session exists and the host has stopped answering" is the difference between a tool that
 *  is debuggable and one that looks healthy while doing nothing. */
public enum SessionState {
    NO_SESSION, HOST_SILENT, HOST_RESPONDING, ENDED,
    /** Joined, and the host has not let this viewer in yet: its person is being asked (D14). Nothing can be done yet. */
    WAITING_FOR_HOST,
    /** The host refused this viewer, or nobody answered there before its question closed. */
    NOT_LET_IN;

    public boolean usable() {
        return this == HOST_RESPONDING;
    }
}
