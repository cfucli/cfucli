package cfucli.relay;

import module java.base;
import cfucli.warren.p2p.*;

/** Which relays warren may fall back to inside a dilated connection, from the relay policy (000M):
 *  the user's own relay if set, else our Worker relay when signed in (anonymous: signaling only),
 *  the volunteers' public transit relay only under PUBLIC, nothing under NONE. When even these
 *  fail, the session itself falls back to the relay door it joined through. */
public final class WarrenRelays {

    static final String PUBLIC_TRANSIT = "tcp:transit.magic-wormhole.io:4001";
    static final AtomicBoolean authSet = new AtomicBoolean();

    public static List<URI> websocket(Settings s) {
        if (s == null) s = new Settings();
        var policy = RelayPolicy.of(s);
        if (policy == RelayPolicy.NONE) return List.of();
        var own = OwnRelay.wsUrl(s);
        if (own.isPresent()) return List.of(own.get());
        if (policy == RelayPolicy.OWN) return List.of();
        return AccountStore.load().map(a -> List.of(URI.create(a.url().replaceFirst("^http", "ws") + "/v1/relay"))).orElse(List.of());
    }

    public static HostPort tcp(Settings s) {
        if (s == null) return null;
        return RelayPolicy.of(s) == RelayPolicy.PUBLIC ? HostPort.parse(PUBLIC_TRANSIT) : null;
    }

    /** Once per process: the account's token goes to the account's own Worker and to no other host. */
    public static void authorize() {
        if (!authSet.compareAndSet(false, true)) return;
        WsAuth.bearer(u -> AccountStore.load()
                .filter(a -> Objects.equals(URI.create(a.url()).getHost(), u.getHost()))
                .map(Account::token));
    }

    private WarrenRelays() {}
}
