package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** cfucli's one Exit (PRP 0012) and the tray's status line, without a screen and without nodes:
 *  the rail's button reaches the question, which stops nothing unless asked to, and F11 is not Exit (it is the
 *  terminals' "keys to the shell" in the one key map, FKey). The
 *  tray itself is tried on runners, never here, because installing it puts a real icon on this
 *  desktop. */
class ExitHeadlessTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static String home;

    @BeforeAll
    static void start() throws Exception {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("exit-test").toString());
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
        // a refresh in a test must never start a real node
        MainWindow.STARTED_NODE.set(true);
        var up = new CountDownLatch(1);
        try {
            Platform.startup(up::countDown);
        } catch (IllegalStateException alreadyRunning) {
            up.countDown();
        }
        Platform.setImplicitExit(false);
        KeysByHand.device();
        assertTrue(up.await(30, TimeUnit.SECONDS));
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static JsonNode j(String s) {
        try {
            return JSON.readTree(s);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static <T> T onFx(Supplier<T> work) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(work.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(30, TimeUnit.SECONDS);
    }

    static NodeCard host() {
        return new NodeCard().node("rtest").role("host").connected(true).prettyId("307 432 925");
    }

    static MainWindow.Snapshot snap(List<NodeCard> nodes, String status, String vault) {
        return new MainWindow.Snapshot(nodes, nodes.isEmpty() ? null : nodes.get(0).node(), status == null ? null : j(status),
                null, null, null, null, null, null, vault == null ? null : j(vault), null);
    }

    /** A window whose Exit is recorded: what it asks, what it stops, and whether it ended. */
    record Probe(MainWindow w, BlockingQueue<String> asked, BlockingQueue<String> calls, BlockingQueue<String> exits, int[] answer) {}

    static Probe probe(List<NodeCard> nodes) throws Exception {
        var p = new Probe(null, new LinkedBlockingQueue<>(), new LinkedBlockingQueue<>(), new LinkedBlockingQueue<>(), new int[] {-1});
        var w = onFx(() -> {
            var m = new MainWindow();
            m.nodesNow = () -> nodes;
            m.nodeCall = (node, verb) -> {
                p.calls().add(node + " " + verb);
                return null;
            };
            m.exit = () -> p.exits().add("exit");
            m.endLeases = () -> p.calls().add("end leases");
            m.askExit = (q, options) -> {
                p.asked().add(q + " | " + String.join(" / ", options));
                return p.answer()[0];
            };
            m.snap = snap(nodes, "{\"signedInAs\":\"asha@example.com\"}", "{\"exists\":true,\"unlocked\":true}");
            m.render();
            return m;
        });
        return new Probe(w, p.asked(), p.calls(), p.exits(), p.answer());
    }

    static void exitNow(Probe p, int answer) throws Exception {
        p.answer()[0] = answer;
        onFx(() -> {
            ExitCfucli.from(p.w());
            return null;
        });
        for (var i = 0; i < 100 && ExitCfucli.ASKING.get(); i++) Thread.sleep(20);
        Thread.sleep(100);
    }

    @Test
    void withNothingRunningExitEndsAtOnceWithoutAsking() throws Exception {
        var p = probe(List.of());
        exitNow(p, -1);
        assertEquals("exit", p.exits().poll(5, TimeUnit.SECONDS));
        assertTrue(p.asked().isEmpty(), "nothing to lose, nothing asked");
        assertEquals("end leases", p.calls().poll(), "every approval ends with Exit (audit M8)");
    }

    @Test
    void exitAsksBeforeStoppingAnything() throws Exception {
        var p = probe(List.of(host()));
        exitNow(p, ExitCfucli.CANCEL);
        var q = p.asked().poll(5, TimeUnit.SECONDS);
        assertNotNull(q);
        assertTrue(q.startsWith("1 session is open."), q);
        assertTrue(q.endsWith("Cancel / Exit, keep them running / Exit and stop everything"), q);
        assertTrue(p.exits().isEmpty() && p.calls().isEmpty(), "Cancel does nothing");

        exitNow(p, -1);
        assertTrue(p.exits().isEmpty() && p.calls().isEmpty(), "Esc on the question does nothing");

        exitNow(p, ExitCfucli.KEEP);
        assertEquals("exit", p.exits().poll(5, TimeUnit.SECONDS));
        assertEquals("end leases", p.calls().poll(), "keeping them stops nothing, but the approvals end (M8)");
        assertTrue(p.calls().isEmpty(), "keeping them stops nothing");

        exitNow(p, ExitCfucli.STOP);
        assertEquals("rtest shutdown", p.calls().poll(5, TimeUnit.SECONDS));
        assertEquals("end leases", p.calls().poll(5, TimeUnit.SECONDS));
        assertEquals("exit", p.exits().poll(5, TimeUnit.SECONDS));
    }

    @Test
    void theRailButtonAsksAndF11IsNotExit() throws Exception {
        var p = probe(List.of(host()));
        p.answer()[0] = ExitCfucli.CANCEL;
        var label = onFx(() -> {
            var buttons = new ArrayList<javafx.scene.Node>();
            MainWindowHeadlessTest.find(p.w().stage.getScene().getRoot(), "exit", buttons);
            var b = (Button) buttons.stream().filter(n -> n instanceof Button).findFirst().orElseThrow();
            MainWindowHeadlessTest.png(p.w().stage.getScene().getRoot(), "window-exit.png");
            b.fire();
            return b.getText() + (b.getGraphic() == null ? "" : " (with a key)");
        });
        assertEquals("Exit cfucli", label, "no key on the rail's Exit");
        var byButton = p.asked().poll(5, TimeUnit.SECONDS);
        for (var i = 0; i < 100 && ExitCfucli.ASKING.get(); i++) Thread.sleep(20);
        onFx(() -> {
            var scene = p.w().stage.getScene();
            javafx.event.Event.fireEvent(scene, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F11, false, false, false, false));
            return null;
        });
        var byKey = p.asked().poll(2, TimeUnit.SECONDS);
        assertNotNull(byButton);
        assertNull(byKey, "F11 outside a terminal does nothing; it never exits");
        assertTrue(p.exits().isEmpty());
    }

    @Test
    void aSessionInTheWindowItselfEndsEitherWay() {
        assertEquals("The session in this window ends when cfucli exits.", ExitCfucli.question(1, true, true));
        assertTrue(ExitCfucli.question(2, true, false).contains("The one in this window ends either way."));
        assertTrue(ExitCfucli.question(0, false, false).startsWith("No session is open, but cfucli is still running in the background."));
    }

    @Test
    void theTrayLineSaysWhoWhetherOnlineAndHowManySessions() {
        assertEquals("asha@example.com · online · 1 session", TrayStatus.line(snap(List.of(host()),
                "{\"signedInAs\":\"asha@example.com\",\"directoryConnected\":true}", "{\"exists\":true,\"unlocked\":true}")));
        assertEquals("asha@example.com · offline", TrayStatus.line(snap(List.of(new NodeCard().node("default").role("idle")),
                "{\"signedInAs\":\"asha@example.com\",\"directoryConnected\":false}", null)));
        assertEquals("Not signed in · 2 sessions", TrayStatus.line(snap(List.of(host(), host().node("r2").role("viewer")), "{}", null)));
        assertEquals("Locked: open cfucli to unlock", TrayStatus.line(snap(List.of(new NodeCard().node("default").role("idle")),
                "{}", "{\"exists\":true,\"unlocked\":false}")));
        assertEquals("No node running", TrayStatus.line(snap(List.of(), null, null)));
    }
}
