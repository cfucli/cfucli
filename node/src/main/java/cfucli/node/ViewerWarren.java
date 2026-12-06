package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** The viewer's part of warren: it starts the visit's warren end over the relay it joined through,
 *  moves the session onto the host's warren door once the dilated connection is up, and back to
 *  the relay when that connection has been down too long. Short outages need no move: subchannel
 *  traffic waits and is re-sent when warren reconnects.
 *  <p>
 *  The relay transport stays open the whole time: it carries warren's mailbox, and it is the door
 *  to fall back to. */
final class ViewerWarren implements AutoCloseable {

    static final Duration TICK = Duration.ofSeconds(1), DOWN_BEFORE_FALLBACK = Duration.ofSeconds(15),
            AFTER_FAILED_MOVE = Duration.ofSeconds(10);

    final ViewerSession viewer;
    final RelayTransport relay;
    final WarrenEnd end;
    final Notices notices;
    RelayTransport door;
    long downSince, nextTry;
    volatile boolean closed;

    ViewerWarren(ViewerSession viewer, RelayTransport relay, WarrenEnd end, Notices notices) {
        this.viewer = viewer;
        this.relay = relay;
        this.end = end;
        this.notices = notices;
    }

    /** Over a relay, with the setting on, and only to a host that offers it. */
    static boolean wanted(RelayTransport t, String sessionId, Settings s) {
        if (t.direct() || !WarrenEnd.enabled(s)) return false;
        try {
            return Meta.flag(t.getMeta(Channels.meta(sessionId)), Meta.WARREN);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static ViewerWarren start(ViewerSession viewer, RelayTransport relay, SessionKeys keys) {
        var notices = new Notices(n -> viewer.note("warren: " + n));
        var w = new ViewerWarren(viewer, relay, WarrenEnd.start(relay, viewer.sessionId(), keys, Role.VIEWER, viewer.settings(), notices), notices);
        Thread.ofVirtual().name("warren watch").start(w::watch);
        return w;
    }

    void watch() {
        while (!closed && !viewer.closed()) {
            try {
                step(System.currentTimeMillis());
                Thread.sleep(TICK);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    void step(long now) {
        var onDoor = door != null && viewer.transport == door;
        if (end.connected()) downSince = 0;
        else if (downSince == 0) downSince = now;
        if (now < nextTry) return;
        if (!onDoor && end.connected()) move(door(), now);
        else if (onDoor && downSince != 0 && now - downSince > DOWN_BEFORE_FALLBACK.toMillis()) move(relay, now);
    }

    RelayTransport door() {
        if (door == null) door = WarrenDoor.client(end.dilation());
        return door;
    }

    void move(RelayTransport to, long now) {
        try {
            viewer.moveTo(to);
        } catch (RuntimeException e) {
            nextTry = now + AFTER_FAILED_MOVE.toMillis();
            notices.accept("could not move the session to " + to.name() + ": " + e.getMessage());
        }
    }

    /** Whether the session is on the host's warren door now. */
    boolean onDoor() {
        return door != null && viewer.transport == door;
    }

    /** The host went quiet on the warren path: back to the relay at once, not after warren's own wait. */
    boolean fallBack() {
        try {
            viewer.moveTo(relay);
            return true;
        } catch (RuntimeException e) {
            notices.accept("could not move the session to " + relay.name() + ": " + e.getMessage());
            return false;
        }
    }

    String waysIn() {
        return WaysIn.describe(end, !viewer.transport.direct(), FirewallCheck.last());
    }

    String path() {
        return end.connected() ? end.path() : null;
    }

    @Override
    public void close() {
        closed = true;
        if (door != null) door.close();
        end.close();
        notices.close();
    }
}
