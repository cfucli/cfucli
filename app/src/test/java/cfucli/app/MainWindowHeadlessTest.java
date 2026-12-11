package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The main window without a screen: JavaFX's headless platform draws it in software, so what the
 *  window shows for a given state can be asserted and written to a PNG on any machine, with nobody
 *  watching. Runs in a scratch home, because the window reads the settings. */
class MainWindowHeadlessTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static String home;

    @BeforeAll
    static void start() throws Exception {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("window-test").toString());
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
        AppNode.SETTLED.countDown();
        var up = new CountDownLatch(1);
        try {
            Platform.startup(up::countDown);
        } catch (IllegalStateException alreadyRunning) {
            up.countDown();
        }
        // Closing the last shown window must not end the toolkit under the next test.
        Platform.setImplicitExit(false);
        KeysByHand.device();
        assertTrue(up.await(30, TimeUnit.SECONDS));
    }

    @BeforeEach
    void noRelaySettings() {
        cfucli.relay.SettingsStore.update(x -> x.restUrl(null).restToken(null).ownRelay(null));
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

    static MainWindow.Snapshot state(String status, String vault) {
        return new MainWindow.Snapshot(List.of(), "default", j(status), null, null, null, null, null, null, j(vault), null);
    }

    static String texts(Node n) {
        var sb = new StringBuilder();
        collect(n, sb);
        return sb.toString();
    }

    static void collect(Node n, StringBuilder sb) {
        if (n instanceof Label l) sb.append(l.getText()).append('\n');
        if (n instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) collect(sp.getContent(), sb);
        if (n instanceof javafx.scene.Parent p) p.getChildrenUnmodifiable().forEach(c -> collect(c, sb));
    }

    @Test
    void noVaultAsksForThePassphraseFirstWithTheWarning() throws Exception {
        var shown = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{}", "{\"exists\":false,\"unlocked\":false}");
            w.render();
            return new Object[] {w.gate.isVisible(), texts(w.gate)};
        });
        assertEquals(true, shown[0]);
        var t = (String) shown[1];
        assertTrue(t.contains("Choose your cfucli passphrase"), t);
        assertTrue(t.contains("no way to recover"), t);
        assertTrue(t.contains("10 characters or more"), t);
    }

    @Test
    void lockedVaultAsksToUnlock() throws Exception {
        var t = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{}", "{\"exists\":true,\"unlocked\":false}");
            w.render();
            return texts(w.gate);
        });
        assertTrue(t.contains("Unlock cfucli"), t);
    }

    @Test
    void lockedVaultOffersForgotPassphrase() throws Exception {
        var found = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{}", "{\"exists\":true,\"unlocked\":false}");
            w.render();
            return hasButton(w.gate, "Forgot passphrase");
        });
        assertTrue(found, "the unlock screen has a Forgot passphrase button");
    }

    /** PRP 0018: the dialog says what is lost and that contacts must add this machine again, and resets only once
     *  the word is typed; lower case is enough. Its picture goes to target/dialog-forgot-passphrase.png. */
    @Test
    void forgotPassphraseWarnsThenResetsOnTheWord() throws Exception {
        var calls = new AtomicInteger();
        var done = new CompletableFuture<JsonNode>();
        var dlg = onFx(() -> {
            ForgotPassphrase.show(null, false, () -> {
                calls.incrementAndGet();
                return j("{\"reset\":true}");
            }, done::complete);
            return javafx.stage.Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage s
                    && "cfucli - forgot passphrase".equals(s.getTitle())).findFirst().orElseThrow();
        });
        var t = onFx(() -> {
            var root = dlg.getScene().getRoot();
            write(root.snapshot(null, null), Paths.get("target", "dialog-forgot-passphrase.png"));
            var field = (javafx.scene.control.TextField) root.lookup(".text-field");
            field.setText("res");
            field.fireEvent(new javafx.event.ActionEvent());
            return texts(root);
        });
        assertTrue(t.contains("must add it again"), t);
        assertTrue(t.contains("your contacts"), t);
        assertTrue(t.contains("this machine's key"), t);
        assertTrue(t.contains("Type the word reset"), "a wrong word is answered, not ignored: " + t);
        assertEquals(0, calls.get());
        onFx(() -> {
            var field = (javafx.scene.control.TextField) dlg.getScene().getRoot().lookup(".text-field");
            field.setText("reset");
            field.fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        assertTrue(done.get(10, TimeUnit.SECONDS).path("reset").asBoolean());
        assertEquals(1, calls.get());
    }

    @Test
    void forgotPassphraseWhileUnlockedExplainsInsteadOfResetting() throws Exception {
        var t = onFx(() -> {
            ForgotPassphrase.show(null, true, () -> { throw new AssertionError("nothing to reset from here"); }, r -> {});
            var s = (javafx.stage.Stage) javafx.stage.Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage x
                    && "cfucli - forgot passphrase".equals(x.getTitle()) && x.isShowing()).reduce((a, b) -> b).orElseThrow();
            var root = s.getScene().getRoot();
            var text = texts(root);
            var field = root.lookup(".text-field");
            s.close();
            return text + (field == null ? "" : "FIELD");
        });
        assertTrue(t.contains("unlocked right now"), t);
        assertTrue(t.contains("restart the computer"), t);
        assertFalse(t.contains("FIELD"), "no way to type the word: there is nothing to reset from here");
    }

    static void write(javafx.scene.image.WritableImage img, Path out) {
        try {
            Files.createDirectories(out.getParent());
            var buf = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (var y = 0; y < buf.getHeight(); y++) for (var x = 0; x < buf.getWidth(); x++) buf.setRGB(x, y, img.getPixelReader().getArgb(x, y));
            ImageIO.write(buf, "png", out.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean hasButton(Node n, String text) {
        if (n instanceof javafx.scene.control.Button b && b.getText() != null && b.getText().contains(text)) return true;
        if (n instanceof javafx.scene.Parent p) for (var c : p.getChildrenUnmodifiable()) if (hasButton(c, text)) return true;
        return false;
    }

    @Test
    void noRelayAtAllForcesSignIn() throws Exception {
        var t = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{}", "{\"exists\":true,\"unlocked\":true}");
            w.render();
            return texts(w.gate);
        });
        assertTrue(t.contains("Sign in to use cfucli"), t);
        assertFalse(t.contains("Go on with your Upstash relay only"), "no way past it without a relay");
    }

    @Test
    void upstashOnlyStronglySuggestsSignInAndCanBeWaived() throws Exception {
        var r = onFx(() -> {
            cfucli.relay.SettingsStore.update(s -> s.restUrl("https://example.upstash.io").restToken("tok"));
            var w = new MainWindow();
            w.snap = state("{}", "{\"exists\":true,\"unlocked\":true}");
            w.render();
            var before = texts(w.gate);
            w.gateAct(w.gateNow(), javafx.scene.input.KeyCode.ESCAPE);
            return new Object[] {before, w.gate.isVisible()};
        });
        assertTrue(((String) r[0]).contains("Go on with your Upstash relay only"), (String) r[0]);
        assertEquals(false, r[1], "Esc goes on");
    }

    @Test
    void signedInShowsTheAccountAndNoGateAndWritesAPicture() throws Exception {
        var out = Paths.get("target", "window-signed-in.png");
        var t = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{\"signedInAs\":\"asha@example.com\",\"directoryConnected\":true}", "{\"exists\":true,\"unlocked\":true}");
            w.render();
            assertFalse(w.gate.isVisible());
            var scene = w.stage.getScene();
            var img = scene.getRoot().snapshot(null, null);
            try {
                Files.createDirectories(out.getParent());
                var buf = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for (var y = 0; y < buf.getHeight(); y++) for (var x = 0; x < buf.getWidth(); x++) buf.setRGB(x, y, img.getPixelReader().getArgb(x, y));
                ImageIO.write(buf, "png", out.toFile());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return texts(w.rail);
        });
        assertTrue(t.contains("asha@example.com"), t);
        assertTrue(Files.size(out) > 5_000, "a picture of the window was drawn");
    }

    @Test
    void thePassphraseDialogIsASquareWindowNotACardInAFrame() throws Exception {
        var out = Paths.get("target", "dialog-passphrase.png");
        var r = onFx(() -> {
            var w = new MainWindow();
            var dlg = w.askPassphrase("Withdraw Ben", "Taking an approval back asks your passphrase.", p -> {});
            var root = dlg.getScene().getRoot();
            var img = root.snapshot(null, null);
            try {
                var buf = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for (var y = 0; y < buf.getHeight(); y++) for (var x = 0; x < buf.getWidth(); x++) buf.setRGB(x, y, img.getPixelReader().getArgb(x, y));
                ImageIO.write(buf, "png", out.toFile());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            dlg.close();
            return root.getStyleClass();
        });
        assertTrue(r.contains("dlgwin") && !r.contains("dlg"), r.toString());
    }

    @Test
    void settingsAccountHasAChangePassphraseControl() throws Exception {
        var t = onFx(() -> {
            var w = new MainWindow();
            w.snap = state("{\"signedInAs\":\"asha@example.com\"}", "{\"exists\":true,\"unlocked\":true}");
            w.outer = "set";
            w.settingsPage = "Account";
            w.render();
            var sb = new StringBuilder();
            buttons(w.centre, sb);
            return sb.toString();
        });
        assertTrue(t.contains("Change passphrase"), t);
    }

    @Test
    void relayUsageIsShownAsTheDaysShareNeverAMonth() throws Exception {
        // the node's answer, built the way the node builds it, so the words come from RelayQuota.statusLine
        var day = cfucli.relay.RelayQuota.from(j("{\"period\":\"day\",\"month\":\"2026-12-07\",\"usedBytes\":12582912,\"quotaBytes\":35651584,"
                + "\"leftBytes\":23068672,\"resetAt\":\"2026-12-07T00:00:00.000Z\",\"poolBytes\":7158278826,\"poolUsedBytes\":1000,\"users\":200,"
                + "\"over\":false,\"busy\":false,\"refused\":null}"));
        var line = cfucli.relay.RelayQuota.statusLine(day);
        var r = onFx(() -> {
            var w = new MainWindow();
            w.snap = new MainWindow.Snapshot(List.of(), "default", j("{\"signedInAs\":\"asha@example.com\"}"), j(cfucli.relay.RelayQuota.json(day)),
                    null, null, null, null, null, j("{\"exists\":true,\"unlocked\":true}"), null);
            w.outer = "set";
            w.settingsPage = "Relays";
            w.render();
            return new String[] {w.usage.getText(), texts(w.centre)};
        });
        assertEquals(line, r[0]);
        assertTrue(r[0].startsWith("Relay today: 12 MiB of your 34 MiB share, resets "), r[0]);
        assertTrue(r[0].endsWith(" your time"), r[0]);
        assertTrue(r[1].contains(line), "Settings, Relays shows the same line: " + r[1]);
        assertTrue(r[1].contains("Today") && !r[1].contains("This month"), r[1]);
        assertFalse(r[0].toLowerCase().contains("month"));
    }

    static void buttons(Node n, StringBuilder sb) {
        if (n instanceof javafx.scene.control.Button b) sb.append(b.getText()).append(' ');
        if (n instanceof javafx.scene.Parent p) p.getChildrenUnmodifiable().forEach(c -> buttons(c, sb));
    }

    @Test
    void aLeasePastNinetyPercentIsMarkedAndRemindedAboutAndCanBeExtended() throws Exception {
        var now = Instant.now();
        var late = "{\"approvals\":[{\"name\":\"Carla\",\"granted\":\"" + now.minus(Duration.ofDays(95)) + "\",\"until\":\"" + now.plus(Duration.ofDays(5)) + "\",\"expired\":false,\"nudge\":true},"
                + "{\"name\":\"Ben\",\"granted\":\"" + now.minus(Duration.ofDays(1)) + "\",\"until\":\"" + now.plus(Duration.ofDays(99)) + "\",\"expired\":false,\"nudge\":false}]}";
        var r = onFx(() -> {
            var w = new MainWindow();
            w.snap = new MainWindow.Snapshot(List.of(), "default", j("{\"signedInAs\":\"asha@example.com\"}"), null, null, null, j(late), null, null,
                    j("{\"exists\":true,\"unlocked\":true}"), null);
            w.outer = "appr";
            w.render();
            var sb = new StringBuilder(texts(w.centre));
            buttons(w.centre, sb);
            var page = sb.toString();
            var warned = new ArrayList<String>();
            collectWarn(w.centre, warned);
            return new Object[] {page, w.leaseNote.getText(), warned};
        });
        var page = (String) r[0];
        assertTrue(page.contains("4 days left") || page.contains("5 days left"), page);
        assertTrue(page.contains("Extend"), "the nudged lease has its Extend button (a button only in the one key map): " + page);
        assertTrue(((String) r[1]).contains("Carla"), "the status bar reminds: " + r[1]);
        @SuppressWarnings("unchecked") var warned = (List<String>) r[2];
        assertTrue(warned.stream().anyMatch(s -> s.contains("left")), "marked");
        assertEquals(1, warned.size(), "only the late one is marked: " + warned);
    }

    @Test
    void localProgramLeasesAreListedReadOnlyOnTheApprovalsPage() throws Exception {
        var leases = "{\"leases\":[{\"tier\":\"FULL\",\"detail\":\"\",\"client\":\"C:/tools/cfucli.exe\",\"expiresAt\":\"" + Instant.now().plus(Duration.ofHours(3)) + "\"}]}";
        var page = onFx(() -> {
            var w = new MainWindow();
            w.snap = new MainWindow.Snapshot(List.of(), "default", j("{\"signedInAs\":\"asha@example.com\"}"), null, null, null, null, null, null,
                    j("{\"exists\":true,\"unlocked\":true}"), null, j(leases));
            w.outer = "appr";
            w.render();
            var sb = new StringBuilder(texts(w.centre));
            buttons(w.centre, sb);
            return sb.toString();
        });
        assertTrue(page.contains("Programs on this machine") && page.contains("cfucli.exe") && page.contains("full"), page);
    }

    @Test
    void aViewerWhoseHostPathIsQuietSaysNotAnsweringForNSeconds() throws Exception {
        var r = onFx(() -> {
            var w = new MainWindow();
            var quiet = new NodeCard().node("rtest").role("viewer").connected(false).prettyId("307 432 925").pathAnswering(false).quietSeconds(42L).detail("watching a host");
            var fine = new NodeCard().node("rtest").role("viewer").connected(true).pathAnswering(true).quietSeconds(0L);
            w.snap = new MainWindow.Snapshot(List.of(quiet), "rtest", j("{\"signedInAs\":\"asha@example.com\"}"), null, null, null, null, null, null,
                    j("{\"exists\":true,\"unlocked\":true}"), null);
            w.outer = "rtest";
            w.inner = "act";
            w.render();
            var shown = texts(w.centre);
            var line = MainWindow.silentLine(fine);
            return new Object[] {shown, line};
        });
        assertTrue(((String) r[0]).contains("not answering for 42 s"), (String) r[0]);
        assertNull(r[1], "an answering host says nothing");
    }

    static void png(Node root, String name) {
        var img = root.snapshot(null, null);
        try {
            var buf = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (var y = 0; y < buf.getHeight(); y++) for (var x = 0; x < buf.getWidth(); x++) buf.setRGB(x, y, img.getPixelReader().getArgb(x, y));
            ImageIO.write(buf, "png", Paths.get("target", name).toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void find(Node n, String cls, List<Node> out) {
        if (n.getStyleClass().contains(cls) && !out.contains(n)) out.add(n);
        if (n instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) find(sp.getContent(), cls, out);
        if (n instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> find(c, cls, out));
    }

    MainWindow.Snapshot oneHost() {
        var card = new NodeCard().node("rtest").role("host").connected(true).prettyId("307 432 925").shell("cmd.exe").transport("LAN direct");
        return new MainWindow.Snapshot(List.of(card), "rtest", j("{\"signedInAs\":\"asha@example.com\"}"), null, null, null, null, null, null,
                j("{\"exists\":true,\"unlocked\":true}"), null);
    }

    @Test
    void aConnectionTabHasACrossThatEndsItsSessionAndHomeAndSettingsHaveNone() throws Exception {
        var asked = new CopyOnWriteArrayList<String>();
        var r = onFx(() -> {
            var w = new MainWindow();
            w.nodeCall = (node, verb) -> {
                asked.add(node + ":" + verb);
                return j("{}");
            };
            w.refreshAfter = () -> {};
            w.snap = oneHost();
            w.outer = "rtest";
            w.render();
            var crosses = new ArrayList<Node>();
            find(w.rail, "tabx", crosses);
            var onTab = crosses.stream().map(c -> c.getParent()).toList();
            var tabsWithCross = onTab.stream().filter(p -> texts(p).contains("Sharing")).count();
            png(w.stage.getScene().getRoot(), "window-tab-cross.png");
            w.endSession("rtest", true);
            return new Object[] {crosses.size(), tabsWithCross, texts(w.rail)};
        });
        assertEquals(1, r[0], "one cross: on the connection, none on Home, Settings or Approvals: " + r[2]);
        assertEquals(1L, r[1], "and it sits on the connection tab");
        for (var i = 0; i < 50 && asked.isEmpty(); i++) Thread.sleep(100);
        assertEquals(List.of("rtest:end"), asked, "the cross ends that node's session");
    }

    @Test
    void everyPersonOnHomeHasARemoveCrossAndDeleteAsksForThePassphrase() throws Exception {
        var r = onFx(() -> {
            var w = new MainWindow();
            w.snap = new MainWindow.Snapshot(List.of(new NodeCard().node("default").role("tray")), "default", j("{\"signedInAs\":\"asha@example.com\"}"), null,
                    j("{\"contacts\":[{\"name\":\"old\",\"fingerprint\":\"ab\",\"notes\":\"\"},{\"name\":\"new\",\"fingerprint\":\"cd\",\"notes\":\"\"}]}"),
                    null, null, null, null, j("{\"exists\":true,\"unlocked\":true}"), null);
            w.outer = "home";
            w.render();
            png(w.stage.getScene().getRoot(), "window-home-remove.png");
            var crosses = new ArrayList<Node>();
            find(w.centre, "tabx", crosses);
            var cards = new ArrayList<Node>();
            find(w.centre, "pc", cards);
            Event.fireEvent(cards.get(0), new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.DELETE, false, false, false, false));
            var dialogs = javafx.stage.Window.getWindows().stream().filter(x -> x instanceof javafx.stage.Stage st && st.getScene() != null
                    && texts(st.getScene().getRoot()).contains("Remove old")).count();
            javafx.stage.Window.getWindows().stream().filter(x -> x instanceof javafx.stage.Stage st && st != w.stage).toList().forEach(x -> ((javafx.stage.Stage) x).close());
            return new Object[] {crosses.size(), dialogs};
        });
        assertEquals(2, r[0], "a cross on each of the two people");
        assertEquals(1L, r[1], "Delete on a card asks for the passphrase to remove it");
    }

    @Test
    void theExchangesAreTheChildrenOfAgenticActivityDrawnAsATree() throws Exception {
        var r = onFx(() -> {
            var w = new MainWindow();
            w.snap = oneHost();
            w.outer = "rtest";
            w.inner = "act";
            w.conn = new MainWindow.Conn("rtest", j("[{\"jobId\":\"a1\",\"command\":\"one\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":0,\"millis\":3000,\"startedAt\":\"1796550000000\"},"
                    + "{\"jobId\":\"a2\",\"command\":\"two\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":0,\"millis\":200,\"startedAt\":\"1796549000000\"},"
                    + "{\"jobId\":\"a3\",\"command\":\"three\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":0,\"millis\":200,\"startedAt\":\"1796548000000\"}]"), "", null, null);
            w.render();
            var root = w.stage.getScene().getRoot();
            root.applyCss();
            root.layout();
            png(root, "window-activity-tree.png");
            var v = new ArrayList<Node>();
            var h = new ArrayList<Node>();
            find(w.centre.getParent(), "treeline-v", v);
            find(w.centre.getParent(), "treeline-h", h);
            return new Object[] {v, h};
        });
        @SuppressWarnings("unchecked") var v = (List<Node>) r[0];
        @SuppressWarnings("unchecked") var h = (List<Node>) r[1];
        assertEquals(3, v.size(), "a line down at each child");
        assertEquals(3, h.size(), "a branch to each child");
        var first = ((javafx.scene.shape.Line) v.get(0)).getEndY();
        var last = ((javafx.scene.shape.Line) v.get(2)).getEndY();
        assertTrue(last < first || first == 0, "the last child ends the line: " + first + " vs " + last);
    }

    @Test
    void anExchangeWrapsLongLinesAndColoursInputOutputAndErrorsApart() throws Exception {
        var r = onFx(() -> {
            var w = new MainWindow();
            w.snap = oneHost();
            w.outer = "rtest";
            w.inner = "job:a1";
            var longLine = "x".repeat(400);
            w.conn = new MainWindow.Conn("rtest", j("[]"), "", j("{\"jobId\":\"a1\",\"command\":\"build\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":1,\"millis\":3000,\"startedAt\":\"1796550000000\","
                    + "\"stdout\":\"compiled 12 files\\n" + longLine + "\\n\",\"stderr\":\"error: cannot find symbol\\n\"}"), null);
            w.render();
            png(w.stage.getScene().getRoot(), "window-exchange-colours.png");
            var runs = new ArrayList<Node>();
            find(w.centre, "termrun", runs);
            var flows = new ArrayList<Node>();
            find(w.centre, "termflow", flows);
            var scrolls = new ArrayList<Node>();
            find(w.centre, "termscroll", scrolls);
            return new Object[] {runs, flows, scrolls};
        });
        @SuppressWarnings("unchecked") var runs = (List<Node>) r[0];
        assertEquals(3, runs.size());
        assertTrue(runs.get(0).getStyleClass().contains("term-in") && runs.get(1).getStyleClass().contains("term-out") && runs.get(2).getStyleClass().contains("term-err"),
                "three colour classes, in this order: input, output, error");
        @SuppressWarnings("unchecked") var scrolls = (List<Node>) r[2];
        assertTrue(((javafx.scene.control.ScrollPane) scrolls.get(0)).isFitToWidth(), "fits the width, so a long line wraps");
        assertTrue(((javafx.scene.text.Text) runs.get(1)).getText().contains("x".repeat(400)));
    }

    static void collectWarn(Node n, List<String> out) {
        if (n instanceof javafx.scene.control.Label l && l.getStyleClass().contains("warn")) out.add(l.getText());
        if (n instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> collectWarn(c, out));
    }

    @Test
    void agenticActivityIsTheLastTabAndAFoldableGroupOfItsExchanges() throws Exception {
        var out = Paths.get("target", "window-connection.png");
        var r = onFx(() -> {
            var w = new MainWindow();
            var card = new NodeCard().node("rtest").role("host").connected(true).prettyId("307 432 925").shell("cmd.exe").transport("LAN direct");
            w.snap = new MainWindow.Snapshot(List.of(card), "rtest", j("{\"signedInAs\":\"asha@example.com\"}"), null, null, null, null, null, null,
                    j("{\"exists\":true,\"unlocked\":true}"), null);
            w.outer = "rtest";
            w.inner = "act";
            w.conn = new MainWindow.Conn("rtest", j("[{\"jobId\":\"a1\",\"command\":\"mvn -q test\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":0,\"millis\":3000,\"startedAt\":\"1796550000000\"},"
                    + "{\"jobId\":\"a2\",\"command\":\"git status\",\"origin\":\"cli\",\"state\":\"done\",\"exitCode\":0,\"millis\":200,\"startedAt\":\"1796549000000\"}]"), "", null, null);
            w.render();
            var open = texts(w.centre);
            w.activityOpen = false;
            w.render();
            var folded = texts(w.centre);
            w.activityOpen = true;
            w.render();
            var img = w.stage.getScene().getRoot().snapshot(null, null);
            try {
                var buf = new java.awt.image.BufferedImage((int) img.getWidth(), (int) img.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for (var y = 0; y < buf.getHeight(); y++) for (var x = 0; x < buf.getWidth(); x++) buf.setRGB(x, y, img.getPixelReader().getArgb(x, y));
                ImageIO.write(buf, "png", out.toFile());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return new String[] {open, folded};
        });
        var open = r[0];
        assertTrue(open.indexOf("Chat and call") < open.indexOf("Agentic activity"), "activity comes last: " + open);
        assertTrue(open.contains("mvn -q test"), open);
        // the summary on the right lists them too; folded, the list under the tab is gone: one mention fewer
        assertEquals(open.split("mvn -q test", -1).length - 1, r[1].split("mvn -q test", -1).length, "folded: the exchanges under the tab are hidden");
    }
}
