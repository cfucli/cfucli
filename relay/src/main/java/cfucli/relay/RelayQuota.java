package cfucli.relay;

import module java.base;
import module java.net.http;

/**
 * Reads the relay day (its share and the day's use) from the Worker this machine relays through, and words it for people: one line for a status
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
        return new RelayUsage().period(n.path("period").asText("")).month(n.path("month").asText()).usedBytes(n.path("usedBytes").asLong())
                .quotaBytes(n.path("quotaBytes").asLong()).leftBytes(n.path("leftBytes").asLong()).resetAt(n.path("resetAt").asText())
                .poolBytes(n.path("poolBytes").asLong()).poolUsedBytes(n.path("poolUsedBytes").asLong()).users(n.path("users").asLong())
                .over(n.path("over").asBoolean()).busy(n.path("busy").asBoolean())
                .refused(n.path("refused").isTextual() ? n.path("refused").asText() : null);
    }

    /** One JSON line, for scripts, agents and the app's IPC. */
    public static String json(RelayUsage u) {
        return LocalWire.line(LocalWire.obj().put("period", u.period()).put("month", u.month()).put("usedBytes", u.usedBytes())
                .put("quotaBytes", u.quotaBytes()).put("leftBytes", u.leftBytes()).put("resetAt", u.resetAt())
                .put("poolBytes", u.poolBytes()).put("poolUsedBytes", u.poolUsedBytes()).put("users", u.users()).put("over", u.over())
                .put("busy", u.busy()).put("refused", u.refused()).put("status", statusLine(u)));
    }

    /** A day answer (a Worker with the daily budget); an older Worker answers a month in the same fields. */
    public static boolean daily(RelayUsage u) {
        return "day".equals(u.period());
    }

    /** For a status bar: {@code Relay today: 12 MiB of your 34 MiB share, resets 02:30 your time}; never a month. */
    public static String statusLine(RelayUsage u) {
        return statusLine(u, ZoneId.systemDefault());
    }

    static String statusLine(RelayUsage u, ZoneId zone) {
        if (!daily(u)) { // a Worker from before the daily budget
            if (u.refused() != null) return "Relay: refused until " + resetDay(u) + " - direct and hole-punched still work";
            return "Relay " + size(u.usedBytes()) + " of " + size(u.quotaBytes()) + " used, " + size(u.leftBytes()) + " left until "
                    + resetDay(u) + (u.busy() ? " (busy today)" : "");
        }
        var resets = "resets " + resetTime(u, zone) + " your time";
        if (u.refused() != null) return "Relay today: not available to you now, " + resets + " - direct and hole-punched still work";
        if (u.over()) return "Relay today: " + size(u.usedBytes()) + ", over your " + size(u.quotaBytes())
                + " share, allowed while the relay has room, " + resets;
        return "Relay today: " + size(u.usedBytes()) + " of your " + size(u.quotaBytes()) + " share, " + resets;
    }

    /** What to tell a person whose relay was refused. */
    public static String refusedMessage(RelayUsage u) {
        return String.join(System.lineSeparator(),
                "The cfucli relay is not available to you right now: " + u.refused() + ".",
                "Still working: direct connections and hole-punched connections, which carry most sessions without any relay.",
                daily(u) ? "The relay's day resets at " + resetTime(u, ZoneId.systemDefault()) + " your time (00:00 UTC)."
                        : "Your relay quota resets on " + resetDay(u) + ".",
                "If you relay a lot, run your own relay on your own free Cloudflare account and get its full quota: cfucli relay own --help");
    }

    /** The next reset as a clock time in the viewer's zone, e.g. {@code 05:30}. */
    public static String resetTime(RelayUsage u, ZoneId zone) {
        try {
            return DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(Instant.parse(u.resetAt()).atZone(zone));
        } catch (RuntimeException e) {
            return String.valueOf(u.resetAt());
        }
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
        return b < 1L << 20 ? (b >> 10) + " KiB" : (b >> 20) + " MiB";
    }
}
