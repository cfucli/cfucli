package cfucli.relay;

import module java.base;
import module java.net.http;
import com.fasterxml.jackson.databind.JsonNode;

/** Finds the Cloudflare relay. First hit wins: the {@code rendezvousUrl} setting (self-hosting, or
 *  a developer's {@code wrangler dev}), then the site's {@code config/relay.json} while it says
 *  {@code live} (so the shared relay can move without a release), then {@link #DEFAULT}, the
 *  shared relay this build ships with. Upstash is used only when a machine configured it and the
 *  relay does not answer, or {@code transportPreference} asks for it.
 *  <p>
 *  The site file is never a hard dependency. A fetch that fails falls back to the last good copy
 *  under {@code ~/cfucli/}, and a copy younger than {@link #FRESH} is used without asking, so an
 *  ordinary start does not wait on GitHub every time. */
public final class Rendezvous {

    public static final URI CONFIG = URI.create("https://cfucli.github.io/config/relay.json");
    public static final String DEFAULT = "https://cfucli-relay.ivan-velikanov-dev.workers.dev";
    public static final String CACHE = "relay.json";
    static final Duration FETCH_TIMEOUT = Duration.ofSeconds(3), FRESH = Duration.ofMinutes(10);

    public static Optional<RendezvousAddress> resolve(Settings s) {
        if (TransportFactory.has(s.rendezvousUrl())) return Optional.of(at(s.rendezvousUrl().trim(), "settings rendezvousUrl"));
        var site = siteConfig();
        var url = site != null && "live".equalsIgnoreCase(site.path("status").asText()) ? site.path("relay_url").asText("") : "";
        return Optional.of(url.isBlank() ? at(DEFAULT, "the shared relay built into this version")
                : at(url, CONFIG.getHost() + " relay.json (live)"));
    }

    /** The site's file: the cached copy while it is fresh, else a fetch (cached on success), else
     *  whatever was cached last, however old. Null when there has never been a good copy. */
    static JsonNode siteConfig() {
        var cache = Home.file(CACHE);
        if (fresh(cache)) {
            var cached = parse(cache);
            if (cached != null) return cached;
        }
        var fetched = fetch();
        if (fetched != null) {
            try {
                Files.writeString(cache, fetched, StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                // a read-only home only costs the cache
            }
            var n = parseText(fetched);
            if (n != null) return n;
        }
        return Files.exists(cache) ? parse(cache) : null;
    }

    static String fetch() {
        try (var http = HttpClient.newBuilder().connectTimeout(FETCH_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var res = http.send(HttpRequest.newBuilder(CONFIG).timeout(FETCH_TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return res.statusCode() == 200 && parseText(res.body()) != null ? res.body() : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static boolean fresh(Path p) {
        try {
            return Files.exists(p) && Files.getLastModifiedTime(p).toInstant().isAfter(Instant.now().minus(FRESH));
        } catch (IOException e) {
            return false;
        }
    }

    static JsonNode parse(Path p) {
        try {
            return parseText(Files.readString(p, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }

    static JsonNode parseText(String text) {
        try {
            var n = LocalWire.parse(text);
            return n != null && n.isObject() ? n : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static RendezvousAddress at(String url, String source) {
        return new RendezvousAddress().url(url).source(source);
    }

    private Rendezvous() {}
}
