package cfucli.relay;

/** A viewer that presented a valid tag, with the public key that identified it.
 *  <p>
 *  The key travels with the keys it produced on purpose. Reading it back from the relay in a
 *  second call leaves a window in which a different viewer overwrites the field, and the host
 *  would then remember the wrong one as the party it just admitted. */
public record ViewerArrival(SessionKeys keys, String viewerKey, boolean warren, String from) {

    /** Where the host starts reading this viewer: the end of its stream when it wrote its key, so
     *  a command sent the moment the join returns is not skipped. An older viewer leaves it out. */
    public String startCursor() {
        return from == null || from.isBlank() ? RelayTransport.LAST_ID : from;
    }
}
