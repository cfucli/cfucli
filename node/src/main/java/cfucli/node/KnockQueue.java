package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Knock;

/** The knocks a door has read and not answered yet, per visitor, each alive only while its visitor still waits
 *  (video agent's D13). A knock that sat in the mailbox while this machine had no contacts was shown minutes later,
 *  after the visitor had given up, and the visitor's fresh knock behind it went unanswered.
 *  <p>
 *  So: a knock lives until the visitor's own deadline ({@code until} in the sealed knock, set from the visitor's wait;
 *  a cfucli 0.8.6 knock carries none, and lives for the two minutes 0.8.6 waits). A dead knock is never shown and never
 *  answered. One question per visitor at a time: a knock that comes while its visitor is being asked about joins that
 *  question, and the answer goes to the visitor's newest live knock, the one they are waiting on. */
final class KnockQueue {

    /** What a cfucli 0.8.6 visitor waits by default, the life of a knock that does not say. */
    static final Duration OLDER_VISITOR_WAIT = Duration.ofMinutes(2);

    final Map<String, List<Knock.Opened>> waiting = new HashMap<>();
    final Set<String> asking = new HashSet<>();

    /** When the visitor stops waiting for an answer to this knock. Never later than the knock's own lifetime. */
    static Instant deadline(JsonNode payload) {
        var at = Instant.ofEpochMilli(payload.path("at").asLong());
        var latest = at.plus(Knock.TTL);
        if (payload.hasNonNull("until")) {
            var until = Instant.ofEpochMilli(payload.path("until").asLong());
            return until.isAfter(latest) ? latest : until;
        }
        return at.plus(OLDER_VISITOR_WAIT);
    }

    static boolean alive(Knock.Opened k, Instant now) {
        return now.isBefore(deadline(k.payload()));
    }

    /** A knock read from the mailbox. True when the caller is to ask about this visitor now; false when the knock is dead,
     *  or joined a question already being asked. */
    synchronized boolean offer(Knock.Opened k, Instant now) {
        if (!alive(k, now)) return false;
        waiting.computeIfAbsent(k.from(), x -> new ArrayList<>()).add(k);
        return asking.add(k.from());
    }

    /** The visitor's newest knock that is still waited on, or null; the older ones are let go. */
    synchronized Knock.Opened newest(String from, Instant now) {
        var list = waiting.getOrDefault(from, List.of());
        Knock.Opened best = null;
        for (var k : list) if (alive(k, now) && (best == null || at(k) >= at(best))) best = k;
        list.removeIf(k -> !alive(k, now));
        return best;
    }

    /** {@code k} was answered: it and every older knock of that visitor are done. */
    synchronized void answered(Knock.Opened k) {
        var list = waiting.get(k.from());
        if (list != null) list.removeIf(x -> at(x) <= at(k));
    }

    /** The question about this visitor is over. False when a live knock of theirs is still waiting (it came in meanwhile):
     *  the caller asks again instead. */
    synchronized boolean finish(String from, Instant now) {
        var list = waiting.getOrDefault(from, new ArrayList<>());
        list.removeIf(k -> !alive(k, now));
        if (!list.isEmpty()) return false;
        waiting.remove(from);
        asking.remove(from);
        return true;
    }

    static long at(Knock.Opened k) {
        return k.payload().path("at").asLong();
    }
}
