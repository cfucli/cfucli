package cfucli.video;

import module java.base;

/** The title card and how long it shows, counted from the first frame it is drawn into, not from when it was asked
 *  for: on macOS the first font load takes seconds, and a card counted from before its drawing was over before it
 *  was ever seen (video agent's D9). */
final class TitleCard {

    final Layer layer;
    final long showNanos;
    final AtomicLong from = new AtomicLong(-1);

    TitleCard(Layer layer, Duration show) {
        this.layer = layer;
        this.showNanos = show.toNanos();
    }

    /** The layer to blend into the frame at {@code now} on the recording's clock, or null once its time is over. */
    Layer at(long now) {
        from.compareAndSet(-1, now);
        return now - from.get() <= showNanos ? layer : null;
    }
}
