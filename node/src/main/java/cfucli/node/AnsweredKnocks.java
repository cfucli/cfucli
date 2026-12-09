package cfucli.node;

import module java.base;
import cfucli.relay.Knock;

/** The knocks this home's door has answered in the last {@link Knock#TTL}, kept in {@code run/} so that a node that
 *  restarts, or takes the door over from one that ended, does not answer them again (audit L4): it reads the mailbox
 *  from the start, and without this every knock under five minutes old was asked about again, started a second session
 *  for a covered contact, or ended the one they were using. A relay replaying a knock is stopped the same way. */
final class AnsweredKnocks {

    final Path file;
    final Set<String> ids = ConcurrentHashMap.newKeySet();

    AnsweredKnocks(Path file) {
        this.file = file;
        load();
    }

    static AnsweredKnocks inRun() {
        return new AnsweredKnocks(cfucli.relay.Home.subdir("run").resolve("knocks-answered.txt"));
    }

    /** True the first time an id is seen by any node of this home within the TTL. */
    synchronized boolean first(String id) {
        if (id == null || id.isBlank() || !id.matches("[0-9a-f]{1,64}")) return false;
        load();
        if (!ids.add(id)) return false;
        try {
            Files.writeString(file, id + " " + System.currentTimeMillis() + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("[node] could not note answered knock " + id + ": " + e.getMessage());
        }
        return true;
    }

    /** What other nodes noted, and the file cut back to the last TTL. */
    synchronized void load() {
        if (!Files.exists(file)) return;
        try {
            var cutoff = System.currentTimeMillis() - Knock.TTL.multipliedBy(2).toMillis();
            var kept = new ArrayList<String>();
            for (var line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                var p = line.strip().split(" ");
                if (p.length != 2) continue;
                try {
                    if (Long.parseLong(p[1]) < cutoff) continue;
                } catch (NumberFormatException e) {
                    continue;
                }
                ids.add(p[0]);
                kept.add(line.strip());
            }
            if (kept.size() < 2000) return;
            Files.write(file, kept.subList(kept.size() - 1000, kept.size()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[node] could not read " + file + ": " + e.getMessage());
        }
    }
}
