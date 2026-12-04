package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** The host's part of warren: a door for viewers that come over a dilated connection, and the
 *  warren end of the visit that asked for one. The door is one more of the host's transports, so
 *  a viewer arriving through it is admitted and attached exactly like one on the loopback, the LAN
 *  or the relay. */
final class HostWarren implements AutoCloseable {

    final String sessionId;
    final Settings settings;
    final WarrenDoor door = new WarrenDoor();
    final Notices notices;
    volatile WarrenEnd end;

    HostWarren(String sessionId, Settings settings, Consumer<String> note) {
        this.settings = settings;
        this.sessionId = sessionId;
        this.notices = new Notices(n -> note.accept("warren: " + n));
    }

    /** Null when there is no relay to meet over, or the setting is off. */
    static HostWarren startIf(String sessionId, RelayTransport relay, Settings s, Consumer<String> note) {
        return relay == null || !WarrenEnd.enabled(s) ? null : new HostWarren(sessionId, s, note);
    }

    RelayTransport doorTransport() {
        return door.transport();
    }

    /** Tells viewers on the relay that this host can be reached over warren. */
    void offer(RelayTransport relay) {
        relay.putMeta(Channels.meta(sessionId), Map.of(Meta.WARREN, "1"), Meta.TTL);
    }

    /** A viewer joined over the relay and asked for warren: its visit gets its own warren end. A
     *  viewer that comes back over the relay without asking (it fell back while warren reconnects)
     *  keeps the one it has. */
    void arrived(RelayTransport t, ViewerArrival a) {
        if (t.direct() || !a.warren()) return;
        var old = end;
        if (old != null) {
            door.stopServing(old.dilation());
            old.close();
        }
        var fresh = WarrenEnd.start(t, sessionId, a.keys(), Role.HOST, settings, notices);
        fresh.onConnected(d -> {
            door.serve(d);
            notices.accept("connected, " + fresh.path());
        });
        end = fresh;
    }

    String waysIn(boolean onRelay) {
        return WaysIn.describe(end, onRelay, FirewallCheck.last());
    }

    /** How the warren connection was made, or null when there is none. */
    String path() {
        var e = end;
        return e == null || !e.connected() ? null : e.path();
    }

    @Override
    public void close() {
        var e = end;
        if (e != null) e.close();
        door.close();
        notices.close();
    }
}
