package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;

import static cfucli.node.VerbClass.*;
import static org.junit.jupiter.api.Assertions.*;

/** Which verbs need a lease, and how much of one. A new verb not named anywhere is FULL. */
class VerbClassTest {

    static VerbClass of(String verb, Map<String, Object> args) {
        return VerbClass.of(verb, Wire.request(verb, args).get("args"));
    }

    @Test
    void openReadFull() {
        assertEquals(OPEN, of("status", Map.of()));
        assertEquals(FULL, of("status", Map.of("showPassword", true)), "the session password is not for anyone who asks");
        assertEquals(OPEN, of("vault", Map.of()));
        assertEquals(OPEN, of("vault", Map.of("do", "status")));
        assertEquals(FULL, of("vault", Map.of("do", "forget", "confirm", "RESET")), "audit M2");
        assertEquals(FULL, of("vault", Map.of("do", "passphrase")));
        assertEquals(OPEN, of("unlock", Map.of()));
        assertEquals(READ, of("sessions", Map.of()));
        assertEquals(CONTENT, of("grep", Map.of()), "recorded content: its own tier (M3)");
        assertEquals(CONTENT, of("tail", Map.of()));
        assertEquals(CONTENT, of("screen", Map.of()));
        assertEquals(CONTENT, of("wait", Map.of()));
        assertEquals(FULL, of("show", Map.of()), "raising and focusing the user's window: an agent with a read lease must not (review L4)");
        assertEquals(FULL, of("hide", Map.of()), "hiding the window hides the REC mark (M3)");
        assertEquals(READ, of("contact", Map.of()));
        assertEquals(READ, of("contact", Map.of("do", "list")));
        assertEquals(FULL, of("contact", Map.of("do", "rename")));
        assertEquals(READ, of("approvals", Map.of("do", "list")));
        assertEquals(FULL, of("approvals", Map.of("do", "grant")));
        assertEquals(READ, of("account", Map.of()));
        assertEquals(FULL, of("account", Map.of("do", "save")));
        assertEquals(READ, of("leases", Map.of()));
        assertEquals(FULL, of("leases", Map.of("do", "clear")));
        assertEquals(FULL, of("lease", Map.of()));
        for (var v : List.of("exec", "keys", "put", "get", "connect", "host", "join", "shutdown", "dir", "forget", "a-verb-added-later"))
            assertEquals(FULL, of(v, Map.of()), v);
    }

    @Test
    void scopeCovers() {
        var read = new CfuScope(READ, null, null);
        var full = CfuScope.full(null, null);
        assertTrue(full.covers(read));
        assertTrue(full.covers(full));
        assertTrue(read.covers(read));
        assertFalse(read.covers(full));
    }
}
