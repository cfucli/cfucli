package cfucli.video;

/** The recording's own time: wall time since the start with the paused stretches taken out, so the file has no gap. */
final class MediaClock {

    long start, pausedTotal, pausedAt;
    boolean paused;

    synchronized void start() {
        start = System.nanoTime();
    }

    synchronized long now() {
        return (paused ? pausedAt : System.nanoTime()) - start - pausedTotal;
    }

    synchronized boolean pause() {
        if (paused) return false;
        paused = true;
        pausedAt = System.nanoTime();
        return true;
    }

    synchronized boolean resume() {
        if (!paused) return false;
        paused = false;
        pausedTotal += System.nanoTime() - pausedAt;
        return true;
    }

    synchronized boolean paused() {
        return paused;
    }
}
