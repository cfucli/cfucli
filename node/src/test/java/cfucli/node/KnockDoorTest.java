package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** One door per machine: a second node of the same home does not listen while the first does, and takes over after it. */
class KnockDoorTest {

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
