package cfucli.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review N6 and the failed-status case: nothing is asked when the node cannot say, or says it would refuse. */
class PassphraseGuardTest {

    static final ObjectMapper M = new ObjectMapper();

    static com.fasterxml.jackson.databind.JsonNode j(String s) {
        try { return M.readTree(s); } catch (Exception e) { throw new RuntimeException(e); }
    }

    @Test
    void aFailedStatusCallIsARefusalNotAPrompt() {
        var e = assertThrows(IllegalStateException.class, () -> Passphrase.guard(() -> { throw new RuntimeException("timed out"); }));
        assertTrue(e.getMessage().contains("nothing is asked"), e.getMessage());
    }

    @Test
    void aRefusalFromTheNodeStopsBeforeAnyPrompt() throws Exception {
        var st = M.readTree("{\"refused\":\"the environment variable JAVA_TOOL_OPTIONS holds JVM options\"}");
        var e = assertThrows(IllegalStateException.class, () -> Passphrase.guard(() -> st));
        assertTrue(e.getMessage().contains("JAVA_TOOL_OPTIONS"));
    }

    @Test
    void aNodeWithNothingToSayAndNoNodeBothPass() throws Exception {
        assertDoesNotThrow(() -> Passphrase.guard(() -> null));
        assertDoesNotThrow(() -> Passphrase.guard(() -> j("{\"exists\":true,\"unlocked\":false}")));
    }
}
