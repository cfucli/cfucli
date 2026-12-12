package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001C phase 3a: one node holds several sessions, and every session verb says which it means. */
class ManySessionsTest {

    static String home;
    static NodeService node;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("many-sessions").toString());
        node = new NodeService("many-sessions", new Settings().lanDirect(false).warren(false));
    }

    @AfterAll
    static void restore() {
        node.close();
        System.setProperty("user.home", home);
    }

    @AfterEach
    void clean() {
        node.dispatch("end", Wire.obj().put("all", true));
    }

    JsonNode host(String label) {
        var a = Wire.obj().put("local", true);
        if (label != null) a.put("label", label);
        return node.dispatch("host", a);
    }

    @Test
    void aNodeHostsTwoSessionsAtOnce() {
        var one = host("alpha");
        var two = host("beta");
        assertNotEquals(one.path("sessionId").asText(), two.path("sessionId").asText());
        assertEquals(2, node.dispatch("status", Wire.obj()).path("sessions").size());
        assertEquals(2, node.liveSessions().size());
    }

    @Test
    void withSeveralSessionsAVerbThatNamesNoneIsRefusedAndListsThem() {
        var one = host("alpha");
        host("beta");
        var e = assertThrows(IllegalStateException.class, () -> node.dispatch("lock", Wire.obj()));
        assertTrue(e.getMessage().contains("--session") && e.getMessage().contains(one.path("sessionId").asText()), e.getMessage());
        var end = assertThrows(IllegalStateException.class, () -> node.dispatch("end", Wire.obj()));
        assertTrue(end.getMessage().contains("alpha") && end.getMessage().contains("beta"), end.getMessage());
    }

    @Test
    void aSessionIsNamedByIdPrettyIdOrLabelAndEndingOneLeavesTheOther() {
        var one = host("alpha");
        var two = host("beta");
        assertTrue(node.dispatch("lock", Wire.obj().put("session", "alpha")).path("locked").asBoolean());
        assertTrue(node.hostSlots().stream().filter(s -> s.id.equals(one.path("sessionId").asText())).findFirst().orElseThrow().host.locked());
        assertFalse(node.hostSlots().stream().filter(s -> s.id.equals(two.path("sessionId").asText())).findFirst().orElseThrow().host.locked());
        node.dispatch("viewonly", Wire.obj().put("session", two.path("prettyId").asText()));
        var ended = node.dispatch("end", Wire.obj().put("session", two.path("sessionId").asText()));
        assertTrue(ended.path("hostClosed").asBoolean());
        assertEquals(List.of(one.path("sessionId").asText()), List.copyOf(node.liveSessions()));
        // the only one left needs no name
        assertTrue(node.dispatch("end", Wire.obj()).path("ended").asBoolean());
        assertTrue(node.liveSessions().isEmpty());
    }

    @Test
    void aLabelNamesOneSessionAtATimeAndAnUnknownNameIsRefused() {
        host("alpha");
        assertThrows(IllegalStateException.class, () -> host("ALPHA"));
        assertThrows(NoSuchElementException.class, () -> node.dispatch("lock", Wire.obj().put("session", "nope")));
    }

    @Test
    void aLabelIsPlainShortTextAndNeverAnId() {
        assertThrows(IllegalArgumentException.class, () -> host("123456789"));
        assertThrows(IllegalArgumentException.class, () -> host("two\nlines"));
        assertThrows(IllegalArgumentException.class, () -> host("x".repeat(41)));
        assertDoesNotThrow(() -> host("build box-1"));
    }

    @Test
    void aNodeHoldsAtMostSixteenSessions() {
        for (var i = 0; i < NodeService.MAX_SESSIONS; i++) host(null);
        var e = assertThrows(IllegalStateException.class, () -> host(null));
        assertTrue(e.getMessage().contains("16"), e.getMessage());
    }

    @Test
    void statusNamesTheSessionItIsAskedAbout() {
        var one = host("alpha");
        var two = host("beta");
        var st = node.dispatch("status", Wire.obj().put("session", "alpha"));
        assertEquals(one.path("sessionId").asText(), st.path("host").path("sessionId").asText());
        var latest = node.dispatch("status", Wire.obj());
        assertEquals(two.path("sessionId").asText(), latest.path("host").path("sessionId").asText());
    }
}
