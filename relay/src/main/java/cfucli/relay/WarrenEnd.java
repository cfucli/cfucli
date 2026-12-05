package cfucli.relay;

import module java.base;
import cfucli.warren.p2p.HostPort;
import cfucli.warren.wormhole.WormholeConfig;
import cfucli.warren.wormhole.dilation.*;
import cfucli.warren.wormhole.session.Channel;

import static cfucli.warren.wormhole.json.Json.obj;

/** One end of a viewer's visit carried by warren: the mailbox on the session's relay, and the
 *  dilated connection it builds (direct, mapped or hole punched; never a third party's relay - the
 *  session's own relay door is the fallback). Starting never blocks: dilation waits for the far end
 *  on a thread of its own, and {@link #onConnected} says when the first connection is up. */
public final class WarrenEnd implements AutoCloseable {

    public static final String APP_ID = "cfucli.github.io/session";

    /** How long a generation may look for a path before a fresh one starts (after a network change,
     *  the old candidates are worthless). Each try costs a few mailbox messages and STUN queries. */
    static final Duration RETRY = Duration.ofSeconds(45);

    /** A session must notice a path that died without a reset (a laptop moved to another network)
     *  in seconds: measured 2026-12-04, warren's 30 s / 60 s defaults took 85 s. Pings are a few
     *  bytes on the direct path, never on the relay. */
    static final Duration PING_EVERY = Duration.ofSeconds(5), DEAD_AFTER = Duration.ofSeconds(15);

    final SessionPostbox postbox;
    final Dilation dilation;
    final CompletableFuture<Dilation> up = new CompletableFuture<>();

    WarrenEnd(SessionPostbox postbox, Dilation dilation) {
        this.postbox = postbox;
        this.dilation = dilation;
    }

    public static boolean enabled(Settings s) {
        return s == null || (!Boolean.FALSE.equals(s.warren()) && !HideIp.on(s));
    }

    public static WarrenEnd start(RelayTransport relay, String sessionId, SessionKeys keys, Role role, Settings s,
                                  Consumer<String> notices) {
        WarrenRelays.authorize();
        var shared = WarrenKeys.shared(keys);
        var cfg = new WormholeConfig();
        var postbox = new SessionPostbox(relay, sessionId, shared, role);
        var versions = new LinkedHashMap<String, Object>(Abilities.versionFields(cfg.quic(), cfg.tcpPunch()));
        versions.put("app_versions", obj(WarrenDoor.SUBPROTOCOL, obj()));
        var channel = new Channel(postbox, APP_ID, versions);
        var d = new Dilation(channel, WarrenRelays.tcp(s), true, Duration.ofMillis(cfg.relayDelayMillis()), notices);
        d.paths().quic(hostPorts(cfg.stunServers()), Duration.ofMillis(cfg.quicDelayMillis()), Duration.ofMillis(cfg.quicRelayDelayMillis()))
                .portMapping(cfg.portMapping()).tcpPunch(hostPorts(cfg.tcpStunServers())).retryEvery(RETRY)
                .wsRelays(WarrenRelays.websocket(s)).keepAlive(PING_EVERY, DEAD_AFTER);
        var end = new WarrenEnd(postbox, d);
        Thread.ofVirtual().name("warren start " + role.wire()).start(() -> end.run(channel, shared));
        return end;
    }

    void run(Channel channel, byte[] shared) {
        try {
            channel.useSharedKey(shared);
            dilation.start().awaitConnected(Duration.ofDays(1));
            up.complete(dilation);
        } catch (Exception e) {
            up.completeExceptionally(e);
        }
    }

    static List<HostPort> hostPorts(String s) {
        return s == null || s.isBlank() ? List.of()
                : Arrays.stream(s.split("[,\\s]+")).filter(x -> !x.isBlank()).map(HostPort::parse).toList();
    }

    /** Runs once the first connection is up (on the thread that brought it up). */
    public void onConnected(Consumer<Dilation> then) {
        up.thenAccept(then);
    }

    public Dilation dilation() {
        return dilation;
    }

    public boolean connected() {
        return up.isDone() && !up.isCompletedExceptionally() && dilation.connected();
    }

    /** How the connection was made, e.g. "quic punched ipv4 ..."; null before the first one. */
    public String path() {
        return dilation.connection();
    }

    @Override
    public void close() {
        dilation.close();
        postbox.close();
        up.cancel(false);
    }
}
