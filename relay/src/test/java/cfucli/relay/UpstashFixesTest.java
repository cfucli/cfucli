package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The Upstash fixes of prp 000902 item 2, which stay in use for machines that configured Upstash:
 *  (a) a reply too large is asked for again in smaller batches instead of for ever, (b) a stream
 *  gets its TTL once it exists, (d) what was consumed is trimmed, (f) streams left without a TTL by
 *  older builds get one, and the fallback to Upstash when the Worker cannot be reached. */
class UpstashFixesTest {

    static final int FRAME = 100 * 1024;

    @Test
    void oversizedReadsShrinkInsteadOfWedging() throws Exception {
        var relay = new UpstashLike(1024 * 1024);
        var sid = Ids.newSessionId();
        var keys = SessionKeys.from(new byte[32], sid);
        var got = new CopyOnWriteArrayList<Long>();
        try (var host = new RelayLink(relay, sid, Role.HOST, keys, RelayTransport.FIRST_ID);
             var viewer = new RelayLink(relay, sid, Role.VIEWER, keys, RelayTransport.FIRST_ID)) {
            for (var i = 0; i < 40; i++) host.send(FrameType.OUTPUT, new byte[FRAME]);
            viewer.start(f -> got.add(f.seq()), e -> {});
            var end = System.nanoTime() + 10_000_000_000L;
            while (got.size() < 40 && System.nanoTime() < end) Thread.sleep(20);
        }
        assertEquals(LongStream.range(0, 40).boxed().toList(), got, "every frame, once, in order");
        assertTrue(relay.refused.get() > 0, "the size limit was actually hit");
        assertFalse(relay.trims.isEmpty(), "(d) the consumed part was trimmed");
    }

    @Test
    void streamGetsItsTtlOnceItExists() {
        var relay = new UpstashLike(Long.MAX_VALUE);
        var sid = Ids.newSessionId();
        try (var viewer = new RelayLink(relay, sid, Role.VIEWER, SessionKeys.from(new byte[32], sid), RelayTransport.FIRST_ID)) {
            viewer.send(FrameType.INPUT, "x");
        }
        assertEquals(Meta.STREAM_TTL.toSeconds(), relay.ttl(Channels.stream(sid, Direction.VIEWER_TO_HOST)));
    }

    @Test
    void sweepGivesLeftoverStreamsATtl() {
        var relay = new UpstashLike(Long.MAX_VALUE);
        var old = Channels.stream(Ids.newSessionId(), Direction.VIEWER_TO_HOST);
        relay.append(old, new byte[1], 10);
        assertEquals(-1, relay.ttl(old));
        assertEquals(1, Sessions.sweep(relay));
        assertEquals(Meta.STREAM_TTL.toSeconds(), relay.ttl(old));
    }

    @Test
    void endedSessionDropsBothStreams() {
        var relay = new UpstashLike(Long.MAX_VALUE);
        var sid = Ids.newSessionId();
        Sessions.dropStreams(relay, sid);
        assertTrue(relay.deleted.containsAll(List.of(Channels.stream(sid, Direction.HOST_TO_VIEWER),
                Channels.stream(sid, Direction.VIEWER_TO_HOST))));
    }

    @Test
    void workerUnreachableNeverMovesToUpstash() throws Exception {
        try (var rest = FakeUpstashRest.start(); var refused = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            refused.close();
            // a relay key makes the address admissible without a sign-in, so it is really tried
            var s = new Settings().rendezvousUrl("http://127.0.0.1:" + refused.getLocalPort() + "/?key=test-key-0123456789")
                    .restUrl(rest.url()).restToken("test-token");
            var e = assertThrows(IllegalStateException.class, () -> TransportFactory.open(s));
            assertTrue(e.getMessage().contains("cloudflare unavailable"), e.getMessage());
            assertFalse(e.getMessage().contains("test-key"), "a relay key is never printed");
        }
    }

    @Test
    void notSignedInSkipsTheSharedRelayAndSaysSo() throws Exception {
        try (var rest = FakeUpstashRest.start()) {
            var s = new Settings().rendezvousUrl("http://127.0.0.1:9").restUrl(rest.url()).restToken("test-token");
            var choice = TransportFactory.open(s);
            try {
                assertEquals("Upstash REST over HTTPS", choice.description());
                assertTrue(choice.notes().contains(TransportFactory.SIGN_IN), choice.notes().toString());
            } finally {
                choice.transport().close();
            }
        }
        try (var rest = FakeUpstashRest.start()) {
            var s = new Settings().rendezvousUrl("http://127.0.0.1:9").restUrl(rest.url()).restToken("test-token");
            assertEquals(TransportFactory.SIGN_IN, assertThrows(IllegalStateException.class, () -> TransportFactory.meeting(s)).getMessage());
        }
        var e = assertThrows(IllegalStateException.class, () -> TransportFactory.open(new Settings().rendezvousUrl("http://127.0.0.1:9")));
        assertEquals(TransportFactory.SIGN_IN, e.getMessage());
    }
}
