package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Audit L4: a knock answered by one node of a home is not answered again by a node that starts later or takes the door
 *  over, and an old entry does not block forever. */
class AnsweredKnocksTest {

    @Test
    void aKnockIsAnsweredOncePerHome() throws IOException {
        var file = Files.createTempDirectory("answered").resolve("knocks-answered.txt");
        var first = new AnsweredKnocks(file);
        assertTrue(first.first("0123456789abcdef01234567"));
        assertFalse(first.first("0123456789abcdef01234567"));
        var afterRestart = new AnsweredKnocks(file);
        assertFalse(afterRestart.first("0123456789abcdef01234567"), "the next node knows it was answered");
        assertTrue(afterRestart.first("ffffffffffffffffffffffff"));
        assertFalse(first.first("ffffffffffffffffffffffff"), "and the first node learns what the next one answered");
        assertFalse(first.first("not an id\nwith a line"), "only knock ids are written");
    }

    @Test
    void entriesOlderThanTheKnockLifetimeAreForgotten() throws IOException {
        var file = Files.createTempDirectory("answered").resolve("knocks-answered.txt");
        var old = System.currentTimeMillis() - Duration.ofHours(1).toMillis();
        Files.writeString(file, "aaaaaaaaaaaaaaaaaaaaaaaa " + old + "\n");
        assertTrue(new AnsweredKnocks(file).first("aaaaaaaaaaaaaaaaaaaaaaaa"), "a knock that old is refused by its seal anyway");
    }
}
