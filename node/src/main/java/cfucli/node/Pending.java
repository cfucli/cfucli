package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** Connect requests waiting for the person to compare fingerprints (audit N3): the rest of the request or approval,
 *  under a ticket the cli sends back with the answer. A ticket not answered in time runs its {@code expired} action
 *  (the approver refuses the knock it holds) and is gone. */
final class Pending {

    static final Duration LIFETIME = Duration.ofMinutes(3);
    static final SecureRandom RANDOM = new SecureRandom();

    record Held(Function<JsonNode, JsonNode> resume, Runnable expired, long until) {}

    final Map<String, Held> held = new ConcurrentHashMap<>();
    final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> Thread.ofPlatform().daemon().name("pending requests").unstarted(r));

    String hold(Function<JsonNode, JsonNode> resume, Runnable expired) {
        var raw = new byte[8];
        RANDOM.nextBytes(raw);
        var ticket = HexFormat.of().formatHex(raw);
        held.put(ticket, new Held(resume, expired, System.nanoTime() + LIFETIME.toNanos()));
        timer.schedule(() -> {
            var h = held.remove(ticket);
            if (h != null) run(h.expired());
        }, LIFETIME.toMillis(), TimeUnit.MILLISECONDS);
        return ticket;
    }

    JsonNode resume(String ticket, JsonNode a) {
        var h = held.remove(ticket);
        if (h == null) throw new NoSuchElementException("that comparison is over (answered, or more than " + LIFETIME.toMinutes()
                + " minutes old); ask again");
        return h.resume().apply(a);
    }

    static void run(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ignored) {
        }
    }
}
