package cfucli.node;

import module java.base;

/** Notices a host that has gone silent. The viewer pings the host and counts everything that comes
 *  back; when nothing has for {@code silentAfter} the path is marked as not answering (status says
 *  so at once, from what the node knows), a warren path falls back to the relay, and when still
 *  nothing has come for {@code giveUpAfter} the session is closed and the node is told why.
 *  <p>
 *  A ping that cannot even be sent (the path is dead and the send waits) never holds the beat: it
 *  runs on its own thread, one at a time. */
final class ViewerHeartbeat implements AutoCloseable {

    /** A direct path is cheap to ask, a relay is metered. Silence is three missed beats, giving up twelve. */
    static final Duration DIRECT_EVERY = Duration.ofSeconds(5), RELAY_EVERY = Duration.ofSeconds(30);

    final ViewerSession viewer;
    final Duration every;
    final Duration silentAfter, giveUpAfter;
    final AtomicBoolean pinging = new AtomicBoolean(), fallingBack = new AtomicBoolean();
    volatile boolean closed;
    volatile long heardAt = System.currentTimeMillis();
    volatile boolean silent;
    volatile long silentSince;
    volatile Runnable onGiveUp = () -> {};

    ViewerHeartbeat(ViewerSession viewer, Duration every) {
        this.viewer = viewer;
        this.every = every;
        this.silentAfter = every.multipliedBy(3);
        this.giveUpAfter = every.multipliedBy(12);
    }

    static ViewerHeartbeat start(ViewerSession viewer, Duration every) {
        var h = new ViewerHeartbeat(viewer, every);
        Thread.ofVirtual().name("viewer heartbeat").start(h::run);
        return h;
    }

    static Duration defaultEvery(boolean direct) {
        var forced = System.getProperty("cfucli.viewer.heartbeat.ms");
        if (forced != null) return Duration.ofMillis(Long.parseLong(forced));
        return direct ? DIRECT_EVERY : RELAY_EVERY;
    }

    /** Anything at all from the host. */
    void heard() {
        heardAt = System.currentTimeMillis();
        if (silent) {
            silent = false;
            viewer.note("the host is answering again");
            viewer.changed();
        }
    }

    /** How long nothing has come from the host, in milliseconds. */
    long quietMillis() {
        return System.currentTimeMillis() - heardAt;
    }

    /** Whether the path has been marked as not answering. */
    boolean notAnswering() {
        return silent;
    }

    void run() {
        while (!closed && !viewer.closed()) {
            try {
                Thread.sleep(Math.max(10, every.toMillis() / 2));
            } catch (InterruptedException e) {
                return;
            }
            beat();
        }
    }

    long lastPing;

    void beat() {
        var now = System.currentTimeMillis();
        // Before the host has let this viewer in it says nothing on purpose (its person is being asked): that is waiting,
        // not silence, and the time it takes is no reason to give up (D14).
        if (!viewer.admitted()) {
            heardAt = now;
            return;
        }
        if (now - lastPing >= every.toMillis() && pinging.compareAndSet(false, true)) {
            lastPing = now;
            Thread.ofVirtual().name("viewer ping").start(() -> {
                try {
                    viewer.link.send(cfucli.relay.FrameType.PING, new byte[0]);
                } catch (RuntimeException ignored) {
                } finally {
                    pinging.set(false);
                }
            });
        }
        var quiet = now - heardAt;
        if (quiet >= giveUpAfter.toMillis()) {
            closed = true;
            viewer.note("the host has not answered for " + quiet / 1000 + " s: this session is closed");
            onGiveUp.run();
        } else if (quiet >= silentAfter.toMillis()) {
            if (!silent) {
                silent = true;
                silentSince = now;
                viewer.note("the host has not answered for " + quiet / 1000 + " s over " + viewer.path());
                viewer.changed();
            }
            fallBack();
        }
    }

    /** Over warren, another way is the relay; once there, the quiet is counted from the move. */
    void fallBack() {
        var w = viewer.warren;
        if (w == null || !w.onDoor() || !fallingBack.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("viewer fallback").start(() -> {
            try {
                if (w.fallBack()) heardAt = System.currentTimeMillis();
            } finally {
                fallingBack.set(false);
            }
        });
    }

    @Override
    public void close() {
        closed = true;
    }
}
