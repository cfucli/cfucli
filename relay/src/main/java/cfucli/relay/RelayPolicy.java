package cfucli.relay;

/**
 * Which relays a cfucli connection may fall back to after direct and hole-punched paths (prp 000L's switch, user:
 * "keep it configurable (user can override) with sensible default"). Setting {@code relayPolicy}.
 */
public enum RelayPolicy {
    /** cfucli peers: own relay if set, else our Worker relay, then Upstash; the volunteers' public transit relay only
     *  for official wormhole clients. */
    AUTO,
    /** Never relay: direct and hole-punched only. */
    NONE,
    /** Only the user's own relay ({@code ownRelay}); nothing of ours. */
    OWN,
    /** As AUTO, and the public magic-wormhole transit relay for cfucli peers too, as a last resort. */
    PUBLIC;

    public static RelayPolicy of(Settings s) {
        try {
            return s.relayPolicy() == null ? AUTO : valueOf(s.relayPolicy().trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return AUTO;
        }
    }

    public String explain() {
        return switch (this) {
            case AUTO -> "direct, hole punching, then your own relay if set, else the cfucli relay, then Upstash";
            case NONE -> "direct and hole punching only, never a relay";
            case OWN -> "direct, hole punching, then only your own relay (cfucli relay own)";
            case PUBLIC -> "as auto, then also the volunteers' public magic-wormhole relay as a last resort";
        };
    }
}
