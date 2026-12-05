package cfucli.relay;

import module java.base;
import module java.net.http;

/**
 * Reads the relay month from the Worker this machine relays through, and words it for people: one line for a status
 * bar, and a plain message for when the relay is refused (what still works, when it resets, how to run your own).
 */
public final class RelayQuota {
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private RelayQuota() {}

    /** Empty when not signed in, or when the relay is the user's own (no quota there but their own plan's). */
    public static Optional<RelayUsage> fetch() throws IOException, InterruptedException {
        var account = AccountStore.load();
        if (account.isEmpty() || OwnRelay.configured()) return Optional.empty();
        var req = HttpRequest.newBuilder(URI.create(account.get().url() + "/v1/relay/usage")).timeout(Duration.ofSeconds(15))
                .header("authorization", "Bearer " + account.get().token()).GET().build();
        var r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        var n = LocalWire.parse(r.body() == null || r.body().isBlank() ? "{}" : r.body());
        if (r.statusCode() != 200) throw new IOException(n.path("error").asText("the rendezvous answered HTTP " + r.statusCode()));
        return Optional.of(from(n));
    }

    /** A usage answer (the rendezvous's, or {@link #json}'s) back into a {@link RelayUsage}. */
    public static RelayUsage from(com.fasterxml.jackson.databind.JsonNode n) {
        return new RelayUsage().month(n.path("month").asText()).usedBytes(n.path("usedBytes").asLong())
                .quotaBytes(n.path("quotaBytes").asLong()).leftBytes(n.path("leftBytes").asLong()).resetAt(n.path("resetAt").asText())
                .busy(n.path("busy").asBoolean()).refused(n.path("refused").isTextual() ? n.path("refused").asText() : null);
    }

    /** One JSON line, for scripts, agents and the app's IPC. */
    public static String json(RelayUsage u) {
        return LocalWire.line(LocalWire.obj().put("month", u.month()).put("usedBytes", u.usedBytes()).put("quotaBytes", u.quotaBytes())
                .put("leftBytes", u.leftBytes()).put("resetAt", u.resetAt()).put("busy", u.busy()).put("refused", u.refused())
                .put("status", statusLine(u)));
    }

    /** For a status bar: {@code Relay 1.2 GiB of 40 GiB used, 38.8 GiB left until 1 Jan}. */
    public static String statusLine(RelayUsage u) {
        if (u.refused() != null) return "Relay: refused until " + resetDay(u) + " - direct and hole-punched still work";
        return "Relay " + size(u.usedBytes()) + " of " + size(u.quotaBytes()) + " used, " + size(u.leftBytes()) + " left until "
                + resetDay(u) + (u.busy() ? " (busy today)" : "");
    }

    /** What to tell a person whose relay was refused. */
    public static String refusedMessage(RelayUsage u) {
        return String.join(System.lineSeparator(),
                "The cfucli relay is not available to you right now: " + u.refused() + ".",
                "Still working: direct connections and hole-punched connections, which carry most sessions without any relay.",
                "Your relay quota resets on " + resetDay(u) + ".",
                "If you relay a lot, run your own relay on your own free Cloudflare account and get its full quota: cfucli relay own --help");
    }

    public static String resetDay(RelayUsage u) {
        try {
            var d = Instant.parse(u.resetAt()).atZone(ZoneOffset.UTC).toLocalDate();
            return d.getDayOfMonth() + " " + d.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + d.getYear();
        } catch (RuntimeException e) {
            return String.valueOf(u.resetAt());
        }
    }

    public static String size(long b) {
        if (b >= 1L << 30) return String.format(Locale.ROOT, "%.1f GiB", b / (double) (1L << 30));
        return (b >> 20) + " MiB";
    }
}
