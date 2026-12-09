package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** One door per machine: a second node of the same home does not listen while the first does, and takes over after it.
 *  In a home of its own: the real one's door is held by the cfucli running on the machine, and is not the test's to take. */
class KnockDoorTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("door-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void onlyOneNodeHoldsTheDoorAtATime() {
        var first = new NodeKnocks(null);
        var second = new NodeKnocks(null);
        assertTrue(first.holdsDoor());
        assertFalse(second.holdsDoor());
        first.giveUpDoor();
        assertTrue(second.holdsDoor());
        second.giveUpDoor();
    }
}
