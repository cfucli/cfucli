package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** How much a verb reaches, which decides whether a caller needs a lease for it. OPEN names no
 *  secret and changes nothing (the tray reads status every few seconds); READ shows sessions,
 *  activity and lists; FULL drives sessions, moves files, connects, changes contacts or stops the
 *  node. A verb not listed here is FULL, so a new verb is guarded until someone decides otherwise. */
public enum VerbClass {
    OPEN, READ, FULL;

    static final Set<String>
            OPEN_VERBS = Set.of("unlock", "ping"),
            READ_VERBS = Set.of("presence", "relayUsage", "online", "requests", "wait", "screen", "locals",
                    "sessions", "summary", "tail", "events", "grep", "jobs", "job", "show", "hide");

    public static VerbClass of(String verb, JsonNode args) {
        var what = Wire.str(args, "do", "");
        return switch (verb) {
            case "status" -> Wire.bool(args, "showPassword", false) ? FULL : OPEN;
            case "vault" -> what.isEmpty() || what.equals("status") || what.equals("forget") ? OPEN : FULL;
            case "contact", "approvals", "leases" -> what.isEmpty() || what.equals("list") ? READ : FULL;
            case "account" -> what.isEmpty() || what.equals("status") ? READ : FULL;
            default -> OPEN_VERBS.contains(verb) ? OPEN : READ_VERBS.contains(verb) ? READ : FULL;
        };
    }
}
