package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** How much a verb reaches, which decides whether a caller needs a lease for it and for how long one may last. OPEN
 *  names no secret and changes nothing (the tray reads status every few seconds); READ shows status and lists (sessions,
 *  contacts, approvals; up to 4 hours from a terminal); CONTENT returns what was recorded (output, keystrokes, commands:
 *  30 minutes, audit M3); FULL drives sessions, moves files, connects, changes contacts, hides the window or stops the
 *  node (30 minutes). A verb not listed here is FULL, so a new verb is guarded until someone decides otherwise. */
public enum VerbClass {
    OPEN, READ, CONTENT, FULL;

    static final Set<String>
            OPEN_VERBS = Set.of("unlock", "ping"),
            READ_VERBS = Set.of("presence", "relayUsage", "online", "requests", "locals", "sessions", "summary", "show"),
            CONTENT_VERBS = Set.of("screen", "tail", "events", "grep", "jobs", "job", "wait");

    public static VerbClass of(String verb, JsonNode args) {
        var what = Wire.str(args, "do", "");
        return switch (verb) {
            case "status" -> Wire.bool(args, "showPassword", false) ? FULL : OPEN;
            case "vault" -> what.isEmpty() || what.equals("status") ? OPEN : FULL;
            case "contact", "approvals", "leases" -> what.isEmpty() || what.equals("list") ? READ : FULL;
            case "account" -> what.isEmpty() || what.equals("status") ? READ : FULL;
            default -> OPEN_VERBS.contains(verb) ? OPEN : READ_VERBS.contains(verb) ? READ : CONTENT_VERBS.contains(verb) ? CONTENT : FULL;
        };
    }
}
