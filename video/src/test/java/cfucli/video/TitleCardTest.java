package cfucli.video;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** D9: the title card shows for its seconds from the first frame it is drawn into, however long its drawing took. */
class TitleCardTest {

    @Test
    void theSecondsCountFromTheFirstFrame() {
        var layer = new Layer(0, 0, 1, 1, new int[] {0xFFFFFFFF}, Long.MAX_VALUE);
        var card = new TitleCard(layer, Duration.ofSeconds(5));
        var first = Duration.ofSeconds(4).toNanos(); // the font took four seconds to load before the first frame
        assertSame(layer, card.at(first));
        assertSame(layer, card.at(first + Duration.ofMillis(4900).toNanos()), "still shown at 4.9 s after the first frame");
        assertNull(card.at(first + Duration.ofMillis(5100).toNanos()), "gone after its five seconds");
    }
}
