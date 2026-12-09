package cfucli.cli;

import module java.base;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import static org.junit.jupiter.api.Assertions.*;

/** What `cfucli record` asks of the node. */
class RecordCmdTest {

    static Map<String, Object> parse(String... argv) {
        var cmd = new RecordCmd();
        new CommandLine(cmd).parseArgs(argv);
        return cmd.args();
    }

    @Test
    void startsHereUnlessTold() {
        var a = parse("start");
        assertEquals("start", a.get("action"));
        assertEquals("here", a.get("side"));
        assertFalse(a.containsKey("title"));
    }

    @Test
    void bothWinsOverFarAndTitlesTakeATypedNewline() {
        var a = parse("start", "--both", "--far", "--title", "Scenario 1\\nsecond line", "--fps", "6");
        assertEquals("both", a.get("side"));
        assertEquals("Scenario 1\nsecond line", a.get("title"));
        assertEquals(6, a.get("fps"));
    }

    @Test
    void anEmptyCaptionRemovesIt() {
        assertEquals("", parse("caption").get("caption"));
        assertEquals("test-b presses F2", parse("caption", "test-b presses F2", "--far").get("caption"));
        assertEquals("far", parse("caption", "x", "--far").get("side"));
    }

    @Test
    void theStatusIsTheDefault() {
        assertEquals("status", parse().get("action"));
    }

    @Test
    void connectAndJoinRecordTheWholeSession() {
        assertEquals(Map.of("record", true, "recordTitle", "a\nb"), Recording.args("a\\nb"));
        assertEquals(Map.of("record", true), Recording.args(null));
    }
}
