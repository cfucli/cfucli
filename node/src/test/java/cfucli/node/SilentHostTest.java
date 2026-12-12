package cfucli.node;

import module java.base;
import cfucli.record.Recorder;
import cfucli.record.Store;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 000Z: a host that goes silent behind a path that no longer answers. The path is a transport
 *  whose every call can be made to wait for ever (fault injection on the door, where warren's
 *  subchannel sits in the real thing). Status, presence and end must never wait on it. */
class SilentHostTest {

    static final String SID = "855416134";
    static String home;
    static NodeService service;

    /** A transport that, once frozen, holds every call until it is thawed. */
    static final class Freezable implements RelayTransport {
        final LocalTransport inner = new LocalTransport(new LocalStore(), false, "warren");
        volatile CountDownLatch frozen = null;

        void freeze() { frozen = new CountDownLatch(1); }
        void thaw() { var f = frozen; frozen = null; if (f != null) f.countDown(); }

        RelayTransport up() {
            var f = frozen;
            if (f != null) {
                try { f.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("interrupted"); }
            }
            return inner;
        }

        @Override public String name() { return "warren"; }
        @Override public boolean direct() { return true; }
        @Override public String append(String s, byte[] p, long m) { return up().append(s, p, m); }
        @Override public List<StreamRecord> read(String s, String f, int c, Duration b) { return up().read(s, f, c, b); }
        @Override public String lastId(String s) { return up().lastId(s); }
        @Override public void putMeta(String k, Map<String, String> f, Duration t) { up().putMeta(k, f, t); }
        @Override public Map<String, String> getMeta(String k) { return up().getMeta(k); }
        @Override public void touch(String k, Duration t) { up().touch(k, t); }
        @Override public void delete(String... k) { up().delete(k); }
        @Override public void ping() { up().ping(); }
        @Override public void close() { }
    }

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("silent-host").toString());
        System.setProperty("cfucli.viewer.heartbeat.ms", "100");
        service = new NodeService("silent-host", new Settings().lanDirect(false).warren(false));
    }

    @AfterAll
    static void restore() {
        service.close();
        System.clearProperty("cfucli.viewer.heartbeat.ms");
        System.setProperty("user.home", home);
    }

    ViewerSession joined(Freezable t, String sid) {
        var db = new Store(Path.of(System.getProperty("user.home"), "viewer-db"));
        var keys = SessionKeys.from(new byte[32], sid);
        var recorder = Recorder.open(db, sid, "viewer", "far-box", "sh", "warren", true);
        var link = new RelayLink(t, sid, Role.VIEWER, keys, RelayTransport.LAST_ID);
        var s = new ViewerSession(t, db, sid, link, recorder, new Settings());
        // a viewer the host had let in (D14: before that, its silence is waiting, not a silent host)
        s.admitted = true;
        link.start(s::onFrame, e -> { });
        s.heartbeat = ViewerHeartbeat.start(s, ViewerHeartbeat.defaultEvery(true));
        service.adoptViewer(s, null, null);
        service.onSessionChange(() -> { });
        s.onGiveUp(() -> service.viewerGaveUp(s));
        return s;
    }

    static boolean until(Duration d, BooleanSupplier c) throws InterruptedException {
        var end = System.nanoTime() + d.toNanos();
        while (System.nanoTime() < end) {
            if (c.getAsBoolean()) return true;
            Thread.sleep(20);
        }
        return c.getAsBoolean();
    }

    @Test
    void aSilentHostIsNoticedStatusAnswersAtOnceAndEndNeverWaits() throws Exception {
        var t = new Freezable();
        var v = joined(t, SID);
        var notes = new CopyOnWriteArrayList<String>();
        v.onActivity(notes::add);
        t.freeze();
        assertTrue(until(Duration.ofSeconds(3), () -> !v.pathAnswering()), "marked as not answering within a few beats");
        assertTrue(notes.stream().anyMatch(n -> n.contains("has not answered")), "and said so: " + notes);

        var asked = System.nanoTime();
        var st = service.dispatch("status", Wire.obj()).path("viewer");
        assertTrue(Duration.ofNanos(System.nanoTime() - asked).toMillis() < 1000, "status answers from what the node knows");
        assertFalse(st.path("pathAnswering").asBoolean());
        assertEquals("HOST_SILENT", st.path("state").asText());
        assertTrue(st.path("detail").asText().contains("not answering"));

        asked = System.nanoTime();
        var ended = service.dispatch("end", Wire.obj());
        assertTrue(Duration.ofNanos(System.nanoTime() - asked).toMillis() < 1000, "end does not wait on the dead path");
        assertTrue(ended.path("viewerClosed").asBoolean());
        assertNull(service.viewer());
        t.thaw();
    }

    @Test
    void aSilentHostLongEnoughClosesTheSessionByItself() throws Exception {
        var t = new Freezable();
        var v = joined(t, "855416135");
        var notes = new CopyOnWriteArrayList<String>();
        v.onActivity(notes::add);
        t.freeze();
        assertTrue(until(Duration.ofSeconds(10), () -> service.viewer() == null), "the node forgot the viewer");
        assertTrue(until(Duration.ofSeconds(5), v::closed));
        assertTrue(notes.stream().anyMatch(n -> n.contains("session is closed")), notes.toString());
        t.thaw();
    }

    @Test
    void anAnswerFromTheHostClearsTheSilence() throws Exception {
        var t = new Freezable();
        var v = joined(t, "855416136");
        var hb = v.heartbeat;
        hb.heardAt -= 400;
        hb.beat();
        assertFalse(v.pathAnswering());
        v.onFrame(Frame.of(FrameType.PONG, 0, new byte[0], Direction.HOST_TO_VIEWER));
        assertTrue(v.pathAnswering());
        service.dispatch("end", Wire.obj());
    }

    @Test
    void aNewJoinReplacesAViewerWhoseHostWentQuiet() throws Exception {
        var t = new Freezable();
        var v = joined(t, "855416139");
        t.freeze();
        assertTrue(until(Duration.ofSeconds(3), () -> !v.pathAnswering()));
        service.replaceSilentViewer(v.sessionId());
        assertNull(service.viewer(), "the quiet viewer is gone without an end");
        assertTrue(until(Duration.ofSeconds(5), v::closed));
        t.thaw();
    }

    @Test
    void anEndThatFinishesLateDoesNotClearTheNextViewer() throws Exception {
        var dead = new Freezable();
        var first = joined(dead, "855416137");
        dead.freeze();
        service.dispatch("end", Wire.obj());
        var fresh = new Freezable();
        var second = joined(fresh, "855416138");
        dead.thaw();
        Thread.sleep(500);
        assertSame(second, service.viewer(), "the first end closing late must leave the new session alone");
        assertFalse(second.closed());
        assertTrue(until(Duration.ofSeconds(3), first::closed));
        service.dispatch("end", Wire.obj());
    }
}
