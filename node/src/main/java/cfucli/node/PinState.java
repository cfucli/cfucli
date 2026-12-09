package cfucli.node;

/** What this machine knows about the key that answered for a person met by email or name (audit N3). */
enum PinState {
    /** pinned and compared with the person: go on */
    VERIFIED,
    /** pinned on an earlier first meeting, never compared: asked again until it is */
    UNVERIFIED,
    /** never seen: compared before the session, or kept as not verified */
    FIRST,
    /** another key is pinned for this person: a second machine of theirs, or someone in the middle; a person decides */
    OTHER;

    String word() {
        return name().toLowerCase();
    }
}
