package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Frames that vanish between sender and receiver - an append that reported success but stored
 *  nothing - are noticed by their seq and had again from the sender; frames the sender no longer
 *  holds are reported lost and delivery goes on. */
class GapRecoveryTest {

    /** Swallows the appends whose number (counted from 0 on its stream) is in {@code lose}. */
    static RelayTransport losing(RelayTransport t, String stream, Set<Integer> lose) {
        var n = new AtomicInteger();
        return (RelayTransport) java.lang.reflect.Proxy.newProxyInstance(RelayTransport.class.getClassLoader(),
                new Class<?>[]{RelayTransport.class}, (p, m, args) -> {
                    if (m.getName().equals("append") && stream.equals(args[0]) && lose.contains(n.getAndIncrement())) return "0-1";
                    try {
                        return m.invoke(t, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    static List<String> run(Set<Integer> lose, int frames, Consumer<RelayLink> beforeReading) throws Exception {
        var store = new UpstashLike(Long.MAX_VALUE);
        var sid = Ids.newSessionId();
        var keys = SessionKeys.from(new byte[32], sid);
        var hostSide = losing(store, Channels.stream(sid, Direction.HOST_TO_VIEWER), lose);
        var got = new CopyOnWriteArrayList<String>();
        var errors = new CopyOnWriteArrayList<String>();
        try (var host = new RelayLink(hostSide, sid, Role.HOST, keys, RelayTransport.FIRST_ID);
             var viewer = new RelayLink(store, sid, Role.VIEWER, keys, RelayTransport.FIRST_ID)) {
            host.start(f -> {}, e -> {});
            for (var i = 0; i < frames; i++) host.send(FrameType.OUTPUT, Integer.toString(i));
            beforeReading.accept(host);
            viewer.start(f -> got.add(f.asText()), e -> errors.add(e.getMessage()));
            var end = System.nanoTime() + Duration.ofSeconds(90).toNanos();
            while (got.size() < frames && System.nanoTime() < end) Thread.sleep(50);
            Thread.sleep(500);
            got.add("|" + viewer.gapStats() + "|" + host.gapStats() + "|" + errors);
        }
        return got;
    }

    @Test
    void lostFramesAreSentAgain() throws Exception {
        var got = run(Set.of(3, 4, 5, 17), 30, h -> {});
        var stats = got.removeLast();
        assertEquals(IntStream.range(0, 30).mapToObj(Integer::toString).toList(), got, stats);
        assertTrue(stats.contains("framesLost 0"), stats);
    }

    @Test
    void framesTheSenderNoLongerHasAreReportedAndSkipped() throws Exception {
        var got = run(Set.of(5), 10, h -> h.sent.wire.clear());
        var stats = got.removeLast();
        assertEquals(IntStream.range(0, 10).filter(i -> i != 5).mapToObj(Integer::toString).toList(), got, stats);
        assertTrue(stats.contains("framesLost 1") && stats.contains("never arrived"), stats);
    }
}
