package cfucli.relay;

import module java.base;

/**
 * Bring your own relay: a copy of cfucli's Worker on the user's own Cloudflare account, given to cfucli as ONE setting,
 * {@code ownRelay}, the Worker's address with its key: {@code https://cfucli-relay.you.workers.dev/?key=<RELAY_KEY>}.
 * The key is the secret set there with {@code wrangler secret put RELAY_KEY}; it keeps strangers off the user's quota.
 */
public final class OwnRelay {
    private OwnRelay() {}

    public static boolean configured() { return value(SettingsStore.load()) != null; }

    static String value(Settings s) {
        var v = s.ownRelay();
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** The WebSocket relay URL to hand to warren, key included; empty when none is set. */
    public static Optional<URI> wsUrl(Settings s) {
        var v = value(s);
        if (v == null) return Optional.empty();
        var u = URI.create(v);
        var scheme = "http".equals(u.getScheme()) ? "ws" : "wss";
        var port = u.getPort() < 0 ? "" : ":" + u.getPort();
        return Optional.of(URI.create(scheme + "://" + u.getHost() + port + "/v1/relay" + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery())));
    }

    /** Why a value cannot be an own relay, or null when it can. */
    public static String refusal(String v) {
        try {
            var u = URI.create(v.trim());
            if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) return "it must start with https://";
            if (u.getHost() == null) return "it has no host name";
            if (u.getRawQuery() == null || !u.getRawQuery().startsWith("key=") || u.getRawQuery().length() < 4 + 16)
                return "it needs the relay key at the end: ?key=<the RELAY_KEY you set with wrangler secret put>, at least 16 characters";
            return null;
        } catch (IllegalArgumentException e) {
            return "it is not a URL: " + e.getMessage();
        }
    }
}
