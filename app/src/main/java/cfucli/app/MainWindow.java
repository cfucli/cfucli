package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import cfucli.node.NodeClient;
import cfucli.node.NodeInfo;
import cfucli.node.VaultForget;
import leasegate.frame.SecretField;

/** The cfucli window (PRP 000V), built to the design approved in PRP 000R (design/, sketch round 5).
 *  <p>
 *  Two layers of vertical tabs. The outer strip has who this machine is signed in as on top, then
 *  Home (never closes), Settings, Approvals and leases, and one tab per connection. Inside a
 *  connection: Agentic activity first, the human-visible terminal, shared screen and chat (both
 *  coming, PRP 000U), then every agentic exchange, newest first.
 *  <p>
 *  It holds no state of its own: everything comes from the nodes running on this machine, read
 *  over the same loopback protocol the cli uses, and only while the window is showing. Home,
 *  sign-in, contacts and approvals are read from one of those nodes; with none running, Home says
 *  so and offers to start one. */
public final class MainWindow {

    static final java.time.Duration REFRESH = java.time.Duration.ofSeconds(3);
    static final java.time.Duration CALL = java.time.Duration.ofSeconds(6);
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    final Stage stage = new Stage();
    /** The end, once ExitCfucli has decided; the tray replaces it so that its icon goes too. */
    Runnable exit = () -> Shutdown.now(null, null);
    /** Esc and the window's close; with no tray on the desktop they minimise instead. */
    Runnable hide = () -> stage.hide();
    /** Seams for ExitCfucli, so it can be tried without nodes or a dialog. */
    Supplier<List<NodeCard>> nodesNow = NodeScan::scan;
    ToIntBiFunction<String, List<String>> askExit = (q, options) -> ExitCfucli.ask(this, q, options);
    Runnable endLeases = cfucli.node.EndLeases::everywhere;
    final VBox rail = new VBox();
    final StackPane centre = new StackPane();
    final HBox keys = new HBox(14);
    final Label usage = new Label("");
    final Label version = new Label("cfucli " + version());
    final Label message = new Label("");
    /** What a window action asks of a node: the verb, answered. A seam so the window can be tried without one. */
    BiFunction<String, String, JsonNode> nodeCall = (node, verb) -> link(node).call(verb, Map.of(), CALL);
    /** What the window does once an action has finished: look again. */
    Runnable refreshAfter = this::refresh;
    /** One short reminder while any lease is past 90% of its time. */
    final Label leaseNote = new Label("");
    /** Whether F2 approves without the passphrase now (leasegate 0.5 presence, CfuPresence). */
    final Label presenceLine = new Label("");
    final Label rec = RecordControl.indicator();
    HBox statusBar;

    /** "home", "set", "appr" or a node name. */
    String outer = "home";
    /** "act", "term" or "job:<id>". */
    String inner = "act";
    String settingsPage = "Account";
    static final List<String> SETTINGS_PAGES = List.of("Account", "Relays", "Window", "Updates");
    /** Whether the exchanges under Agentic activity show; the group folds like a group of tabs. */
    boolean activityOpen = true;

    /** The session this window holds itself (PRP 0019): its own in-process node, the viewer on it and the real terminal. */
    /** One viewed session this window holds itself: the viewer on the app's node and its real terminal (PRP 0019, 001C 3b). */
    static final class OwnView {
        final cfucli.node.ViewerSession session;
        /** Set instead of {@code session} for a session this machine shares. */
        final cfucli.node.HostSession hosted;
        final TerminalView view;
        /** Shrinks the terminal's font while the tab is too small for the host's columns, so lines never wrap (PRP 19). */
        final HostFit fit;
        boolean sized;

        OwnView(cfucli.node.HostSession hosted, TerminalView view) {
            this.session = null;
            this.hosted = hosted;
            this.view = view;
            this.fit = null;
        }

        OwnView(cfucli.node.ViewerSession session, TerminalView view, HostFit fit) {
            this.session = session;
            this.hosted = null;
            this.view = view;
            this.fit = fit;
        }
    }

    /** The sessions this window views itself, by session id; touched on the FX thread only. */
    final Map<String, OwnView> owns = new LinkedHashMap<>();

    /** The session id in a connection id ({@code node#session}), or null for a bare node name. */
    static String sessionOf(String conn) {
        var at = conn == null ? -1 : conn.indexOf('#');
        return at < 0 ? null : conn.substring(at + 1);
    }

    static String nodeOf(String conn) {
        var at = conn == null ? -1 : conn.indexOf('#');
        return at < 0 ? conn : conn.substring(0, at);
    }

    /** The session the open tab shows, when this window views it itself. */
    OwnView current() {
        var sid = sessionOf(outer);
        return sid == null ? null : owns.get(sid);
    }
    /** F11: the embedded terminal passes the function keys to the far shell. */
    boolean shellKeys;

    volatile Snapshot snap = Snapshot.EMPTY;
    volatile Conn conn = Conn.EMPTY;
    /** This window approving what other programs ask of each node that trusts it. */
    final ApproverLinks approverLinks = new ApproverLinks();
    Timeline ticker;
    final AtomicBoolean busy = new AtomicBoolean();
    /** Why the node the window started on its own did not come up, said on Home rather than only in a log. */
    static volatile String startFailure;
    /** In place of a node's refusal while this window is not let in yet. */
    static final String LOCKED = "cfucli is locked";
    /** The sign-in screen over everything, when there is one to show. */
    final StackPane gate = new StackPane();
    /** Set when the person chose to go on with Upstash alone, for as long as this window lives. */
    boolean gateWaived;

    record Snapshot(List<NodeCard> nodes, String queryNode, JsonNode status, JsonNode usage, JsonNode contacts,
                    String contactsError, JsonNode approvals, String approvalsError, JsonNode online, JsonNode vault, JsonNode presence, JsonNode leases) {
        Snapshot(List<NodeCard> nodes, String queryNode, JsonNode status, JsonNode usage, JsonNode contacts, String contactsError,
                 JsonNode approvals, String approvalsError, JsonNode online, JsonNode vault, JsonNode presence) {
            this(nodes, queryNode, status, usage, contacts, contactsError, approvals, approvalsError, online, vault, presence, null);
        }

        static final Snapshot EMPTY = new Snapshot(List.of(), null, null, null, null, null, null, null, null, null, null, null);

        boolean vaultLocked() {
            return vault != null && vault.path("exists").asBoolean(false) && !vault.path("unlocked").asBoolean(false);
        }

        /** The node is unlocked, but not by this window: the passphrase once lets this window in. */
        boolean windowNotTrusted() {
            return vault != null && vault.path("exists").asBoolean(false) && vault.path("unlocked").asBoolean(false)
                    && !vault.path("trusted").asBoolean(true);
        }

        /** What the view shows, so an unchanged refresh can be skipped. */
        String key() {
            var cards = nodes.stream().map(n -> String.join("|", n.connId(), String.valueOf(n.role()), String.valueOf(n.sessionId()),
                    String.valueOf(n.connected()), String.valueOf(n.locked()), String.valueOf(n.viewOnly()),
                    String.valueOf(n.transport()), String.valueOf(n.detail()), String.valueOf(n.recording()), String.valueOf(n.farRecording()))).toList();
            // not the whole status: it carries counters that change every call and would redraw the window for nothing
            var st = status == null ? "" : text(status, "signedInAs") + "|" + text(status, "picture") + "|" + status.path("directoryConnected").asBoolean(false);
            return cards + "#" + queryNode + "#" + st + "#" + usage + "#" + contacts + "#" + contactsError
                    + "#" + approvals + "#" + approvalsError + "#" + vault + "#" + (online == null ? "" : online.findValuesAsText("identity")) + "#" + presence + "#" + leases;
        }

        String signedInAs() {
            return status == null ? null : text(status, "signedInAs");
        }

        Optional<NodeCard> node(String name) {
            return nodes.stream().filter(n -> n.connId().equals(name)).findFirst();
        }

        List<NodeCard> connections() {
            return nodes.stream().filter(n -> "host".equals(n.role()) || "viewer".equals(n.role())).toList();
        }
    }

    record Conn(String node, JsonNode jobs, String terminal, JsonNode job, String error) {
        static final Conn EMPTY = new Conn(null, null, "", null, null);
    }

    public MainWindow() {
        Shutdown.beforeExit = () -> {
            for (var o : List.copyOf(owns.values())) {
                try {
                    o.view.close();
                } catch (RuntimeException ignored) {
                }
            }
            owns.clear();
        };
        // -Dcfucli.window.open=<outer>[:<inner>] opens on a given tab: for screenshots and support.
        var open = System.getProperty("cfucli.window.open");
        if (open != null && !open.isBlank()) {
            var parts = open.split(":", 2);
            outer = parts[0];
            if (parts.length > 1) inner = parts[1];
            if (outer.startsWith("set/")) {
                settingsPage = outer.substring(4);
                outer = "set";
            }
        }
        build();
    }

    // ---------------------------------------------------------------- frame

    void build() {
        var bar = new HBox(18);
        bar.getStyleClass().add("statusbar");
        keys.setAlignment(Pos.CENTER_LEFT);
        var check = new Label("Update (" + FKey.UPDATE.key() + ")");
        check.getStyleClass().add("link");
        check.setOnMouseClicked(e -> checkUpdates());
        message.getStyleClass().add("warn");
        // a word about what just happened, not a state: "passphrase set" stayed in the bar all day; something still
        // going on (ends in "…") stays until it is replaced
        var fade = new PauseTransition(javafx.util.Duration.seconds(20));
        fade.setOnFinished(x -> {
            if (!message.getText().endsWith("…")) message.setText("");
        });
        message.textProperty().addListener((o, was, is) -> {
            if (is != null && !is.isEmpty()) fade.playFromStart();
        });
        leaseNote.getStyleClass().add("warn");
        for (var l : List.of(usage, version, check, leaseNote, presenceLine, rec)) l.setMinWidth(Region.USE_PREF_SIZE);
        var keysClip = new javafx.scene.shape.Rectangle();
        keysClip.widthProperty().bind(keys.widthProperty());
        keysClip.heightProperty().bind(keys.heightProperty());
        keys.setClip(keysClip);
        keys.widthProperty().addListener((o, was, is) -> fitKeys());
        keys.setMinWidth(0);
        keys.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(keys, Priority.ALWAYS);
        bar.getChildren().addAll(keys, rec, message, leaseNote, presenceLine, usage, version, check);
        bar.widthProperty().addListener((o, was, is) -> fitKeys());
        message.widthProperty().addListener((o, was, is) -> fitKeys());
        usage.widthProperty().addListener((o, was, is) -> fitKeys());
        presenceLine.widthProperty().addListener((o, was, is) -> fitKeys());
        leaseNote.widthProperty().addListener((o, was, is) -> fitKeys());
        rec.widthProperty().addListener((o, was, is) -> fitKeys());
        this.statusBar = bar;

        var body = new HBox(SideColumn.of(rail, () -> ExitCfucli.from(this)), centre);
        HBox.setHgrow(centre, Priority.ALWAYS);
        // Neither column may push the status bar off the window, however much they hold.
        rail.setMinHeight(0);
        centre.setMinHeight(0);
        centre.setMinWidth(0);
        body.setMinHeight(0);
        bar.setMinHeight(30);
        message.setMinWidth(0);

        gate.getStyleClass().add("shade");
        gate.setVisible(false);
        var root = new BorderPane(new StackPane(body, gate, SideColumn.titleBar(stage)));
        root.setBottom(bar);
        root.getStyleClass().add("window");
        // never larger than the screen: at 1180 wide a 1024x768 screen cut off the tabs on the left
        var screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        var scene = new Scene(root, Math.min(1180, screen.getWidth() - 16), Math.min(720, screen.getHeight() - 40));
        scene.getStylesheets().add(MainWindow.class.getResource("/cfucli/app/window.css").toExternalForm());
        Keys.noMnemonics(root);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        typed = new HandTyped(scene, pass1, pass2);

        stage.initStyle(StageStyle.EXTENDED);
        Ui.icons(stage, Icons.TRAY_ACCENT);
        stage.setTitle("cfucli");
        stage.setScene(scene);
        stage.setOnShown(e -> {
            DarkTitleBar.apply(stage);
            refresh();
        });
        stage.setOnCloseRequest(e -> {
            // Closing hides: the tray keeps running, and every session belongs to its own window.
            e.consume();
            hide.run();
        });
        ticker = new Timeline(new KeyFrame(javafx.util.Duration.millis(REFRESH.toMillis()), e -> refresh()));
        ticker.setCycleCount(Animation.INDEFINITE);
        stage.showingProperty().addListener((o, was, is) -> {
            if (is) ticker.play(); else ticker.stop();
            typed.watch(is && asksPassphrase(shownGate));
        });
        render();
    }

    public void show() {
        approverLinks.start();
        stage.show();
        onScreen();
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
    }

    /** Shown again from the tray or a second start, the window came back partly off the screen (seen on a runner):
     *  it is moved back within the screen it is mostly on. */
    void onScreen() {
        var screens = javafx.stage.Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        var b = (screens.isEmpty() ? javafx.stage.Screen.getPrimary() : screens.getFirst()).getVisualBounds();
        if (stage.getWidth() > b.getWidth()) stage.setWidth(b.getWidth());
        if (stage.getHeight() > b.getHeight()) stage.setHeight(b.getHeight());
        stage.setX(Math.clamp(stage.getX(), b.getMinX(), b.getMaxX() - stage.getWidth()));
        stage.setY(Math.clamp(stage.getY(), b.getMinY(), b.getMaxY() - stage.getHeight()));
    }

    void key(KeyEvent e) {
        if (isConn() && e.getCode() == KeyCode.SPACE && inner.equals("act") && !inOwnTerminal(e) && !(e.getTarget() instanceof TextInputControl)) {
            activityOpen = !activityOpen;
            render();
            e.consume();
            return;
        }
        // F9 in a passphrase box shows what was typed; it must not also share the machine
        if (e.getCode() == KeyCode.F9 && gate.isVisible()) return;
        if (gate.isVisible()) {
            gateKey(e);
            if (e.isConsumed()) return;
        }
        if (e.isControlDown() && (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.UP)) {
            moveOuter(e.getCode() == KeyCode.DOWN ? 1 : -1);
            e.consume();
            return;
        }
        if (e.isAltDown() || e.isControlDown()) return;
        // the shell has the function keys (F11): all of them go to the terminal, except F11 itself
        if (shellKeys && inOwnTerminal(e) && e.getCode() != FKey.SHELL_KEYS.code) return;
        if (inOwnTerminal(e) && !e.getCode().isFunctionKey()) return;
        var f = FKey.of(e.getCode());
        if (f.isPresent()) {
            // a question over the window (the passphrase screens) has its own keys; behind it only F5 still works
            if (gate.isVisible() && f.get() != FKey.UPDATE) return;
            if (fkey(f.get())) e.consume();
            return;
        }
        switch (e.getCode()) {
            case ESCAPE -> {
                // Esc in a box being typed into belongs to the box; elsewhere it hides the window to the tray
                if (e.getTarget() instanceof TextInputControl) return;
                hide.run();
            }
            default -> {
                if (isConn() && (e.getCode() == KeyCode.UP || e.getCode() == KeyCode.DOWN)
                        && !(e.getTarget() instanceof TextInputControl)) {
                    moveInner(e.getCode() == KeyCode.DOWN ? 1 : -1);
                    e.consume();
                } else if ((e.getCode() == KeyCode.PAGE_DOWN || e.getCode() == KeyCode.PAGE_UP) && !(e.getTarget() instanceof TextInputControl)) {
                    // one key for the next tab, for hands that combinations hurt; inside the terminal PgDn stays the shell's
                    moveOuter(e.getCode() == KeyCode.PAGE_DOWN ? 1 : -1);
                    e.consume();
                } else if ("set".equals(outer) && (e.getCode() == KeyCode.UP || e.getCode() == KeyCode.DOWN)
                        && !(e.getTarget() instanceof TextInputControl) && !(e.getTarget() instanceof Spinner<?>)) {
                    var i = SETTINGS_PAGES.indexOf(settingsPage) + (e.getCode() == KeyCode.DOWN ? 1 : -1);
                    settingsPage = SETTINGS_PAGES.get(Math.clamp(i, 0, SETTINGS_PAGES.size() - 1));
                    render();
                    keepKeys();
                    e.consume();
                }
                return;
            }
        }
        e.consume();
    }

    /** The main window's part of the one key map (FKey); false when the key means nothing on this tab. */
    boolean fkey(FKey f) {
        switch (f) {
            case UPDATE -> checkUpdates();
            case SHARE -> share();
            case CONNECT -> spawn("--join");
            case ADD_PERSON -> {
                if (!"home".equals(outer)) return false;
                addContact();
            }
            case RECORD -> {
                if (!isConn()) return false;
                RecordControl.toggle(snap.node(outer).orElse(null), message::setText, this::refresh);
            }
            case MATCH_HOST -> {
                if (!ownTerminalShowing()) return false;
                matchHost();
            }
            case END -> {
                if (!isConn()) return false;
                endSession();
            }
            case SHELL_KEYS -> {
                if (!ownTerminalShowing()) return false;
                shellKeys(!shellKeys);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** F11 in the connection tab, as in the session windows: the far shell gets F1 to F12 (F11 excepted) until F11 again. */
    void shellKeys(boolean on) {
        shellKeys = on;
        message.setText(on ? "the shell has the function keys - F11 takes them back" : "the function keys are the window's again");
        render();
    }

    boolean isConn() {
        return !List.of("home", "set", "appr").contains(outer);
    }

    List<String> outerOrder() {
        var order = new ArrayList<>(List.of("home", "set", "appr"));
        snap.connections().forEach(c -> order.add(c.connId()));
        return order;
    }

    void moveOuter(int by) {
        var order = outerOrder();
        var i = Math.max(0, order.indexOf(outer));
        selectOuter(order.get(Math.floorMod(i + by, order.size())));
    }

    void selectOuter(String to) {
        outer = to;
        inner = "act";
        conn = Conn.EMPTY;
        render();
        keepKeys();
        if (isConn()) refreshConn();
    }

    /** A page drawn again leaves nothing focused, and JavaFX then gives the focus to the page's first box: on the
     *  Window page the next Down changed the tab count from 100 to 90 instead of moving on (Windows runner). The keys
     *  stay with the window until the person picks a box. */
    void keepKeys() {
        centre.requestFocus();
    }

    void moveInner(int by) {
        var order = new ArrayList<>(List.of("term", "act"));
        if (conn.jobs() != null && activityOpen) conn.jobs().forEach(j -> order.add("job:" + text(j, "jobId")));
        var i = Math.max(0, order.indexOf(inner));
        selectInner(order.get(Math.max(0, Math.min(order.size() - 1, i + by))));
    }

    void selectInner(String to) {
        inner = to;
        render();
        refreshConn();
    }

    // ---------------------------------------------------------------- data

    void refresh() {
        if (!busy.compareAndSet(false, true)) return;
        Thread.ofPlatform().name("window-refresh").daemon().start(() -> {
            try {
                var s = read();
                Platform.runLater(() -> {
                    var title = s.vault() != null && s.vault().path("testVault").asBoolean(false) ? "cfucli - TEST VAULT" : "cfucli";
                    if (!title.equals(stage.getTitle())) stage.setTitle(title);
                    // Re-drawing rebuilds the view, which would reset scrolling and focus every few
                    // seconds; so only when something actually changed.
                    if (s.key().equals(snap.key()) && !snap.nodes().isEmpty() && !RecordControl.changed(s.nodes())) return;
                    snap = s;
                    pruneHosted(s);
                    if (isConn() && s.node(outer).isEmpty() && !s.nodes().isEmpty()) outer = "home";
                    render();
                });
                if (isConn()) refreshConn();
            } finally {
                busy.set(false);
            }
        });
    }

    static Snapshot read() {
        // the app takes its node before anything is read; this is a worker thread, so waiting is fine
        AppNode.await(java.time.Duration.ofSeconds(30));
        var nodes = NodeScan.scan();
        var q = AppNode.host() != null ? AppNode.host().node()
                : nodes.stream().filter(n -> !"unreachable".equals(n.role())).map(NodeCard::node).findFirst().orElse(null);
        if (q == null) {
            // none: the app could not take the name and nothing else runs; the reason is on Home
            startFailure = AppNode.problem;
            return new Snapshot(nodes, null, null, null, null, null, null, null, null, null, null, null);
        }
        var c = link(q);
        var status = quiet(() -> c.call("status", Map.of(), CALL));
        var usage = quiet(() -> c.call("relayUsage", Map.of(), CALL));
        var vault = quiet(() -> c.call("vault", Map.of("do", "status"), CALL));
        // Not let in yet (locked, or this window has not proved the passphrase): asking for contacts would only bring
        // back a refusal written for a terminal, shown behind the unlock screen, or ask another window every 3 s.
        if (vault != null && (!vault.path("exists").asBoolean(true)
                || !vault.path("unlocked").asBoolean(false) || !vault.path("trusted").asBoolean(true)))
            return new Snapshot(nodes, q, status, usage, null, LOCKED, null, LOCKED, null, vault, null, null);
        JsonNode contacts = null, approvals = null, online = null;
        String contactsError = null, approvalsError = null;
        try {
            contacts = c.call("contact", Map.of("do", "list"), CALL);
        } catch (RuntimeException e) {
            contactsError = Dialogs.reason(e);
        }
        try {
            approvals = c.call("approvals", Map.of("do", "list"), CALL);
        } catch (RuntimeException e) {
            approvalsError = Dialogs.reason(e);
        }
        if (status != null && text(status, "signedInAs") != null) online = quiet(() -> c.call("online", Map.of(), CALL));
        var presence = contacts == null ? null : quiet(() -> c.call("presence", Map.of(), CALL));
        var leases = quiet(() -> c.call("leases", Map.of("do", "list"), CALL));
        return new Snapshot(nodes, q, status, usage, contacts, contactsError, approvals, approvalsError, online, vault, presence, leases);
    }

    void refreshConn() {
        var node = outer;
        var want = inner;
        var cap = Math.max(1, Optional.ofNullable(cfucli.relay.SettingsStore.load().agenticTabs()).orElse(100));
        Thread.ofPlatform().name("window-conn").daemon().start(() -> {
            var c = link(node);
            JsonNode jobs = null, job = null;
            String terminal = "", error = null;
            try {
                jobs = c.call("jobs", Map.of("limit", cap), CALL);
                if (want.equals("term") && !owns.containsKey(String.valueOf(sessionOf(node)))) {
                    var rows = c.call("tail", Map.of("streams", "shell", "n", 80), CALL);
                    var sb = new StringBuilder();
                    rows.forEach(r -> sb.append(text(r, "plain") != null ? text(r, "plain") : Objects.toString(text(r, "text"), "")));
                    terminal = sb.toString();
                }
                if (want.startsWith("job:")) job = c.call("job", Map.of("jobId", want.substring(4)), CALL);
            } catch (RuntimeException e) {
                error = Dialogs.reason(e);
            }
            var got = new Conn(node, jobs, terminal, job, error);
            Platform.runLater(() -> {
                if (!node.equals(outer) || got.equals(conn)) return;
                conn = got;
                render();
            });
        });
    }

    static JsonNode quiet(Supplier<JsonNode> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- render

    void render() {
        renderRail();
        Node view = switch (outer) {
            case "home" -> home();
            case "set" -> settings();
            case "appr" -> approvals();
            default -> connection();
        };
        centre.getChildren().setAll(view);
        renderGate();
        var u = snap.usage();
        usage.setText(u != null && text(u, "status") != null ? text(u, "status") : "");
        var nudged = nudgedLeases();
        leaseNote.setText(nudged.isEmpty() ? "" : nudged.size() == 1
                ? "a lease for " + text(nudged.get(0), "name") + " is nearly over: extend it in Approvals and leases"
                : nudged.size() + " leases are nearly over: extend them in Approvals and leases");
        presenceLine.setText(snap.queryNode() == null || snap.vaultLocked() ? "" : CfuPresence.line());
        presenceLine.setTooltip(presenceLine.getText().isEmpty() ? null : new Tooltip(CfuPresence.why()));
        renderKeys();
    }

    void renderRail() {
        rail.getChildren().clear();
        RecordControl.show(rec, snap.nodes());
        var me = new HBox(10);
        me.getStyleClass().add("me");
        me.setAlignment(Pos.CENTER_LEFT);
        var who = snap.signedInAs();
        if (who != null && RecordControl.hidingAccount()) {
            me.getChildren().addAll(avatarLetter("●", "#f85149"), new VBox(new Label("Signed in"), small("the account is hidden while the screen is recorded")));
        } else if (who != null) {
            var connected = snap.status() != null && snap.status().path("directoryConnected").asBoolean(false);
            me.getChildren().addAll(avatar(who, text(snap.status(), "picture")),
                    new VBox(new Label(who), row(5, dot(connected ? "on" : "away"), small(connected ? "default Cloudflare relay" : "relay not reached yet"))));
        } else {
            var off = new Label("Not signed in");
            off.getStyleClass().add("warn");
            var how = new Label(snap.queryNode() == null ? "no node running" : "Settings, Account signs in");
            how.getStyleClass().add("small");
            me.getChildren().addAll(avatarLetter("?", "#555555"), new VBox(off, how));
        }
        rail.getChildren().add(me);
        rail.getChildren().add(tab("home", "🏠", "Home", "people and machines"));
        rail.getChildren().add(tab("set", "⚙", "Settings", null));
        rail.getChildren().add(tab("appr", "🔑", "Approvals and leases", "who may connect"));
        var conns = snap.connections();
        rail.getChildren().add(group("CONNECTIONS" + (conns.isEmpty() ? "" : " (" + conns.size() + ")")));
        for (var c : conns) {
            var live = Boolean.TRUE.equals(c.connected());
            var t = tabWith(c.connId(), dot(live ? "on" : "away"), connTitle(c), connSub(c));
            // The cross ends the session, as the user asked: the basic control is on the tab itself (F8 does the same).
            var x = new Label("✕");
            x.getStyleClass().add("tabx");
            x.setMinWidth(Region.USE_PREF_SIZE);
            x.setTooltip(new Tooltip("End this session (F8)"));
            x.setOnMouseClicked(e -> {
                e.consume();
                endSession(c.connId(), false);
            });
            t.getChildren().addAll(grow(new Region()), x);
            rail.getChildren().add(t);
        }
        if (conns.isEmpty()) rail.getChildren().add(pad(small("none yet - F9 shares this machine, F10 connects to one")));
    }

    static String connTitle(NodeCard c) {
        return ("host".equals(c.role()) ? "Sharing" : "Viewing") + (c.prettyId() == null ? "" : " · " + c.prettyId());
    }

    static String connSub(NodeCard c) {
        var state = NodeScan.pill(c);
        return c.node() + " · " + state + (c.transport() == null ? "" : " · " + c.transport());
    }

    HBox tab(String id, String icon, String title, String sub) {
        var ic = new Label(icon);
        ic.getStyleClass().add("ic");
        return tabWith(id, ic, title, sub);
    }

    HBox tabWith(String id, Node icon, String title, String sub) {
        var text = new VBox(new Label(title));
        if (sub != null) text.getChildren().add(small(sub));
        Node lead = icon;
        if (icon instanceof Circle) {
            var holder = new StackPane(icon);
            holder.setMinWidth(22);
            lead = holder;
        }
        var box = new HBox(10, lead, text);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("tab-item");
        if (id.equals(outer)) box.getStyleClass().add("sel");
        box.setOnMouseClicked(e -> selectOuter(id));
        return box;
    }

    void renderKeys() {
        keys.getChildren().clear();
        // every key here comes from the one map (FKey), with its own words
        var pairs = switch (outer) {
            case "home" -> List.of("Enter", "connect", FKey.ADD_PERSON.key(), FKey.ADD_PERSON.does, FKey.SHARE.key(), FKey.SHARE.does,
                    FKey.CONNECT.key(), FKey.CONNECT.does, "PgDn", "next tab");
            case "set" -> List.of("Up/Down", "pages", FKey.UPDATE.key(), FKey.UPDATE.does, "PgDn", "next tab");
            case "appr" -> List.of("PgDn", "next tab", "PgUp", "previous tab");
            default -> ownTerminalShowing()
                    ? List.of(FKey.MATCH_HOST.key(), FKey.MATCH_HOST.does, FKey.RECORD.key(), FKey.RECORD.does, FKey.END.key(), FKey.END.does,
                            FKey.SHELL_KEYS.key(), shellKeys ? "take the keys back from the shell" : FKey.SHELL_KEYS.does, "PgDn", "next tab")
                    : List.of("Up/Down", "inner tabs", FKey.RECORD.key(), FKey.RECORD.does, FKey.END.key(), FKey.END.does, "PgDn", "next tab");
        };
        for (var i = 0; i + 1 < pairs.size(); i += 2) {
            var k = new Label(pairs.get(i));
            k.getStyleClass().add("kbd");
            var entry = row(5, k, new Label(pairs.get(i + 1)));
            for (var n : entry.getChildren()) ((Label) n).setMinWidth(Region.USE_PREF_SIZE);
            keys.getChildren().add(entry);
        }
        Platform.runLater(this::fitKeys);
    }

    /** Shows as many keys, from the left, as the status bar has room for; the rest are left out whole. */
    void fitKeys() {
        if (statusBar == null) return;
        // What the key hints may use is exactly the width the bar's layout gave them (the other items keep their own
        // width), so nothing is guessed: at 1280 px and at 150% scaling the REC text overlapped the hints because the
        // old sum of the others' widths lagged behind a layout pass. The hints are also clipped to that width.
        var room = keys.getWidth() - 8;
        var used = 0.0;
        for (var n : keys.getChildren()) {
            n.setVisible(true);
            n.setManaged(true);
        }
        for (var n : keys.getChildren()) {
            var w = ((HBox) n).prefWidth(-1) + 14;
            used += w;
            if (used > room) {
                n.setVisible(false);
                n.setManaged(false);
            }
        }
    }

    // ---------------------------------------------------------------- sign-in gate

    enum Gate { NONE, SETUP, UNLOCK, FORCE, SUGGEST }

    final SecretField pass1 = Secrets.field("");
    final SecretField pass2 = Secrets.field("");
    final Label passProblem = new Label("");
    /** Whether what is in those two was typed by hand here, which is what starts presence. */
    HandTyped typed;
    Gate shownGate = Gate.NONE;

    static boolean asksPassphrase(Gate g) {
        return g == Gate.SETUP || g == Gate.UNLOCK;
    }

    /** What the sign-in screen must say now (user, 2026-12-05): with no relay at all, signing in is
     *  required; with Upstash or an own relay set but no sign-in, it is strongly suggested and can be
     *  waived; once signed in, nothing. A locked vault hides the sign-in, so it asks to unlock first. */
    Gate gateNow() {
        if (snap.queryNode() != null && snap.windowNotTrusted()) return Gate.UNLOCK;
        if (snap.queryNode() == null || snap.signedInAs() != null) return Gate.NONE;
        // First of all, the passphrase: the sign-in, contacts and approvals are kept under it.
        if (snap.vault() != null && !snap.vault().path("exists").asBoolean(true)) return Gate.SETUP;
        if (snap.vaultLocked()) return Gate.UNLOCK;
        var s = cfucli.relay.SettingsStore.load();
        var other = s.restUrl() != null || s.ownRelay() != null;
        if (!other) return Gate.FORCE;
        // waived once is waived: it came back at every start of the window, one more question each day
        return gateWaived || Boolean.TRUE.equals(s.signInWaived()) ? Gate.NONE : Gate.SUGGEST;
    }

    void renderGate() {
        var g = gateNow();
        gate.setVisible(g != Gate.NONE);
        typed.watch(stage.isShowing() && asksPassphrase(g));
        if (g == Gate.NONE) {
            gate.getChildren().clear();
            shownGate = g;
            return;
        }
        // Re-drawing the passphrase screen would lose what is being typed into it.
        if (g == shownGate && asksPassphrase(g)) return;
        shownGate = g;
        var box = new VBox(10);
        box.getStyleClass().add("dlg");
        box.setMaxSize(560, Region.USE_PREF_SIZE);
        switch (g) {
            case SETUP -> {
                var refusedNew = cfucli.node.AgentRefusal.reason();
                if (refusedNew != null) {
                    box.getChildren().addAll(h3("cfucli will not make a vault here"), note(refusedNew));
                } else {
                pass1.setPromptText("passphrase, 6 characters or more");
                pass2.setPromptText("the same again");
                pass2.setVisible(true);
                pass2.setManaged(true);
                var warn = new Label("There is no way to recover this passphrase. Nobody, including the makers of cfucli, can recover it. "
                        + "If you forget it, the only way on is to throw the vault away and start again with a new passphrase: you lose your sign-in, your contacts and approvals, and every contact must add this machine again.");
                warn.setWrapText(true);
                warn.getStyleClass().add("warnline");
                warn.setMaxWidth(Double.MAX_VALUE);
                box.getChildren().addAll(h3("Choose your cfucli passphrase"),
                        note("cfucli keeps your sign-in, contacts and approvals locked under a passphrase on this machine. "
                                + "It can be simple and memorable, for example a few ordinary words: 6 characters or more, just not an obvious one like 1234567890 or qwertyuiop."),
                        warn, pass1, pass2, passProblem, row(10, button("Enter  Create", true, this::submitPassphrase)));
                var agentWarn = cfucli.node.AgentRefusal.warning();
                if (agentWarn != null) box.getChildren().add(3, note(agentWarn));
                }
            }
            case UNLOCK -> {
                var refused = cfucli.node.AgentRefusal.reason();
                if (refused != null) {
                    box.getChildren().addAll(h3("cfucli will not unlock here"), note(refused));
                } else {
                var agentWarn = cfucli.node.AgentRefusal.warning();
                if (agentWarn != null) box.getChildren().add(note(agentWarn));
                pass1.setPromptText("passphrase");
                pass2.setVisible(false);
                pass2.setManaged(false);
                box.getChildren().addAll(h3("Unlock cfucli"),
                        note(snap.windowNotTrusted()
                                ? "cfucli is already unlocked on this machine. Type the passphrase once to let this window in;"
                                  + " it then approves what other programs ask of cfucli."
                                : "Your sign-in, contacts and approvals are kept locked under your passphrase."),
                        pass1, passProblem, row(10, button("Enter  Unlock", true, this::submitPassphrase),
                                button("F4  Forgot passphrase", false, this::forgotPassphrase)));
                }
            }
            case FORCE -> box.getChildren().addAll(h3("Sign in to use cfucli"),
                    note("cfucli needs a relay to reach other machines, and none is set up here. Signing in lets you use the "
                            + "default cfucli relay, lets people find you, and lets each side see who the other really is."),
                    opt("F2", "Sign in with Google", "recommended; opens the browser", true),
                    opt("F3", "Import an Upstash relay file…", "your own relay instead; signing in is still recommended", false));
            default -> {
                var mine = cfucli.relay.SettingsStore.load().ownRelay() != null ? "your own relay" : "your Upstash relay";
                box.getChildren().addAll(h3("Sign in to a cfucli relay?"),
                        note("Only " + mine + " is set up. Sign in as well, so cfucli can use the default relay "
                                + "when that one is slow or full, people can find you, and each side can see who the other is."),
                        opt("F2", "Sign in with Google", "strongly recommended", true),
                        opt("Esc", "Go on with " + mine + " only", "the other side will see you as anonymous; Settings, Account signs in later", false));
            }
        }
        gate.getChildren().setAll(box);
        if (asksPassphrase(g)) {
            passProblem.getStyleClass().setAll("label", "warn");
            Secrets.onEnter(pass1, () -> {
                if (pass2.isVisible()) pass2.requestFocus(); else submitPassphrase();
            });
            Secrets.onEnter(pass2, () -> submitPassphrase());
            Platform.runLater(pass1::requestFocus);
        }
        if (g == Gate.UNLOCK) StdinPassphrase.take().ifPresent(p -> {
            var text = new String(p);
            Arrays.fill(p, '\0');
            unlockWith(text, false, false);
        });
    }

    /** Creates the vault (first run) or unlocks it, in the node, from the window. */
    void submitPassphrase() {
        var create = shownGate == Gate.SETUP;
        var p = pass1.getText();
        if (create) {
            var weak = littlejlib.weakpass.WeakPass.problem(p, cfucli.relay.Vault.MIN_LENGTH, "cfucli");
            if (weak.isPresent()) {
                passProblem.setText(weak.get());
                return;
            }
            if (!p.equals(pass2.getText())) {
                passProblem.setText("The two passphrases differ.");
                return;
            }
        }
        unlockWith(p, create, typed.byHand(pass1) && (!create || typed.byHand(pass2)));
    }

    /** {@code byHand}: every key of it was pressed on this computer's keyboard, so once the node finds it right the person
     *  is known to be here and an approval already waiting takes F2 alone (001J). */
    void unlockWith(String p, boolean create, boolean byHand) {
        var node = snap.queryNode();
        passProblem.setText(create ? "Creating…" : "Unlocking…");
        Thread.ofPlatform().daemon().start(() -> {
            String error = null;
            try {
                link(node).call("unlock", Map.of("passphrase", p, "create", create), java.time.Duration.ofMinutes(1));
                approverLinks.kick();
            } catch (RuntimeException e) {
                error = Dialogs.reason(e);
            }
            var err = error;
            Platform.runLater(() -> {
                if (err != null) {
                    passProblem.setText(create || !err.contains("not right") ? err : err + "  Forgotten it? F4 starts again with a new one.");
                    pass1.clear();
                    pass2.clear();
                    pass1.requestFocus();
                    return;
                }
                CfuPresence.typed(byHand);
                pass1.clear();
                pass2.clear();
                passProblem.setText("");
                message.setText(create ? "passphrase set - keep it safe" : "unlocked");
                refresh();
            });
        });
    }

    void gateAct(Gate g, KeyCode code) {
        switch (code) {
            case F2 -> {
                if (g == Gate.UNLOCK) unlockDialog(); else signIn();
            }
            case F3 -> {
                if (g == Gate.FORCE) importUpstash();
            }
            case ESCAPE -> {
                if (g == Gate.SUGGEST) {
                    gateWaived = true;
                    try {
                        cfucli.relay.SettingsStore.update(x -> x.signInWaived(true));
                    } catch (RuntimeException ignored) {
                        // not remembered: asked again at the next start, no worse than before
                    }
                    renderGate();
                }
            }
            default -> {}
        }
    }

    /** While the gate shows, only its own keys, F5 and Ctrl+arrows reach the window. */
    void gateKey(KeyEvent e) {
        var g = gateNow();
        if (g == Gate.NONE) return;
        // Typing a passphrase: every key belongs to the field, but for the way out of a forgotten one.
        if (g == Gate.UNLOCK && Keys.plain(e, KeyCode.F4)) {
            forgotPassphrase();
            e.consume();
        }
        if (asksPassphrase(g)) return;
        if (e.isControlDown() || e.getCode() == KeyCode.F5) return;
        gateAct(g, e.getCode());
        e.consume();
    }

    Node opt(String key, String title, String detail, boolean selected) {
        var k = new Label(key);
        k.getStyleClass().add("key");
        var box = new HBox(10, k, new VBox(bold(title), sub(detail)));
        box.getStyleClass().add("opt");
        if (selected) box.getStyleClass().add("sel");
        box.setAlignment(Pos.CENTER_LEFT);
        var code = key.equals("Esc") ? KeyCode.ESCAPE : KeyCode.valueOf(key);
        box.setOnMouseClicked(e -> gateAct(gateNow(), code));
        return box;
    }

    static Label h3(String t) {
        var l = new Label(t);
        l.getStyleClass().add("h3");
        return l;
    }

    // ---------------------------------------------------------------- home

    Node home() {
        var box = content();
        box.getChildren().add(h1("People and machines"));
        if (snap.queryNode() == null) {
            var failed = startFailure;
            box.getChildren().add(placeholder("No cfucli node is running on this machine yet.",
                    "Your contacts, sign-in and approvals are kept by a node. Take it up here, or share this machine (F9)."
                    + (failed == null ? "" : "\n\nThe node of this app did not come up: " + failed),
                    button("Start the node", false, this::startNode)));
            return box;
        }
        var cards = new FlowPane(14, 14);
        var people = new ArrayList<Node>();
        var online = new HashMap<String, JsonNode>();
        if (snap.online() != null) snap.online().forEach(o -> online.put(text(o, "identity"), o));
        if (snap.contacts() != null) {
            for (var c : snap.contacts().path("contacts")) {
                var name = text(c, "name");
                var sub = Objects.toString(text(c, "notes"), "");
                var who = snap.presence() == null ? null : snap.presence().path("people").get(name);
                var on = who != null && who.path("online").asBoolean(false);
                var dot = who == null ? "off" : on ? "on" : "off";
                var state = who == null ? "presence unknown" : on ? "online" : "offline";
                var label = who == null ? null : text(who, "label");
                var person = who == null ? null : text(who, "name");
                var detail = (label == null ? "" : label + " · ") + state + (sub.isBlank() ? "" : " · " + sub);
                // pinned on a first meeting by email or name and never compared (audit N3): said on the card, with its key
                var verified = c.path("verified").asBoolean(true);
                var fp = Objects.toString(text(c, "fingerprint"), "");
                if (!verified) detail = "NOT VERIFIED · key " + fp + " · " + detail;
                people.add(card(person != null && !person.equalsIgnoreCase(name) ? name + " (" + person + ")" : name, detail, dot,
                        who == null ? null : text(who, "picture"), () -> connect(name), () -> removeContact(name),
                        verified ? null : () -> verifyContact(name, fp)));
            }
        }
        for (var o : online.values()) {
            var id = text(o, "identity");
            if (snap.contacts() != null && contains(snap.contacts().path("contacts"), id)) continue;
            people.add(card(id, text(o, "node") + " · online", "on", null, null));
        }
        if (LOCKED.equals(snap.contactsError())) {
            // the unlock (or first passphrase) screen is over this page; underneath, one quiet line
            box.getChildren().add(note(snap.vault() != null && !snap.vault().path("exists").asBoolean(true)
                    ? "Choose your passphrase first: your contacts are kept under it."
                    : "Your contacts are locked. Unlock cfucli with your passphrase to see them."));
            return box;
        }
        if (snap.contactsError() != null) {
            box.getChildren().add(note("Contacts are locked: " + snap.contactsError() + ". Unlock with your passphrase to see them."));
            box.getChildren().add(row(10, button("Unlock…", false, this::unlockDialog)));
        }
        if (people.isEmpty() && snap.contactsError() == null)
            box.getChildren().add(note("No contacts yet. Add one with its key (F3)."));
        cards.getChildren().addAll(people);
        box.getChildren().add(sub((people.size() == 1 ? "1 person or machine" : people.size() + " people and machines")
                + " · double-click or Enter to connect, Delete to remove, V to mark a new contact verified"));
        box.getChildren().add(scroll(cards));
        box.getChildren().add(row(10,
                button(FKey.ADD_PERSON.on("Add person"), false, () -> addContact()),
                button(FKey.SHARE.on("Share this machine"), false, this::share),
                button(FKey.CONNECT.on("Connect by session id"), false, () -> spawn("--join"))));
        return box;
    }

    static boolean contains(JsonNode arr, String name) {
        for (var c : arr) if (Objects.equals(text(c, "name"), name)) return true;
        return false;
    }

    Node card(String name, String detail, String dot, String picture, Runnable open) {
        return card(name, detail, dot, picture, open, null);
    }

    Node card(String name, String detail, String dot, String picture, Runnable open, Runnable remove) {
        return card(name, detail, dot, picture, open, remove, null);
    }

    /** {@code verify}: the contact is not verified (audit N3); the card says so in red, and V or a click on "Verify…" marks
     *  it after the keys were compared on a call. */
    Node card(String name, String detail, String dot, String picture, Runnable open, Runnable remove, Runnable verify) {
        var text = new VBox(bold(name), row(6, dot(dot), sub(detail)));
        if (verify != null) {
            var mark = new Label("not verified: compare keys, then Verify… (V)");
            mark.getStyleClass().add("rec");
            mark.setCursor(javafx.scene.Cursor.HAND);
            mark.setOnMouseClicked(e -> {
                e.consume();
                verify.run();
            });
            text.getChildren().add(mark);
        }
        var box = new HBox(12, avatar(name, picture), text);
        if (remove != null) {
            var x = new Label("✕");
            x.getStyleClass().add("tabx");
            x.setMinWidth(Region.USE_PREF_SIZE);
            x.setTooltip(new Tooltip("Remove this person (Delete)"));
            x.setOnMouseClicked(e -> {
                e.consume();
                remove.run();
            });
            box.getChildren().addAll(grow(new Region()), x);
        }
        box.getStyleClass().add("pc");
        box.setPrefWidth(270);
        box.setFocusTraversable(true);
        if (open != null) {
            box.setOnMouseClicked(e -> {
                box.requestFocus();
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) open.run();
            });
            box.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ENTER) open.run();
                else if (e.getCode() == KeyCode.DELETE && remove != null) remove.run();
                else if (e.getCode() == KeyCode.V && !e.isShortcutDown() && !e.isAltDown() && verify != null) verify.run();
            });
        }
        box.focusedProperty().addListener((o, was, is) -> {
            if (is) box.getStyleClass().add("sel"); else box.getStyleClass().remove("sel");
        });
        return box;
    }

    /** Marks a contact pinned on a first meeting as verified, once its key was compared on a call (audit N3): the
     *  passphrase, as pinning a key does. */
    void verifyContact(String who, String theirKey) {
        var vk = snap.vault();
        var mine = vk == null ? "" : Objects.toString(text(vk, "fingerprint"), "");
        askPassphrase("Verify " + who, who + " was pinned on a first meeting by email or name; whoever ran the relay could have put its"
                + " own key there. On a call, read the key of this machine to them and have them read theirs. Their machine: " + theirKey
                + ". This machine: " + mine + ". Mark verified only if both match; otherwise remove them. This asks your passphrase.", p ->
                act("Marking " + who + " verified", () -> {
                    link(node()).call("contact", Map.of("do", "verify", "name", who, "passphrase", p), CALL);
                    return who + " is verified: leases and approvals can now be given to them";
                }));
    }

    /** Forgets a contact and its key: the passphrase again, as adding one does. Its approvals are taken back with it. */
    void removeContact(String who) {
        askPassphrase("Remove " + who, "This forgets " + who + " and their key, and takes back any approval given to them. "
                + "To connect again, add their card again. This asks your passphrase.", p ->
                act("Removing " + who, () -> {
                    var c = link(node());
                    try {
                        c.call("approvals", Map.of("do", "revoke", "name", who, "passphrase", p), CALL);
                    } catch (RuntimeException noApproval) {
                        // none to take back
                    }
                    c.call("contact", Map.of("do", "remove", "name", who, "passphrase", p), CALL);
                    return "removed " + who;
                }));
    }

    /** A window of its own that knocks on {@code contact}; a name that cannot be passed safely is refused (R2-4). */
    void spawnConnect(String contact) {
        try {
            spawn(Relaunch.connect(contact));
        } catch (IllegalArgumentException e) {
            message.setText(e.getMessage());
        }
    }

    void connect(String contact) {
        // Every connect is a tab of this window on the app's own node (PRP 001C 3b); only an app with no node of its own
        // (it could not start one) still gets a window of its own.
        var main = AppNode.host();
        if (main == null) {
            spawnConnect(contact);
            message.setText("knocking on " + contact + " - a window opens when they let you in");
            return;
        }
        connectHere(contact);
    }

    /** Runs the session in this process, on the app's node, and shows it as a tab with the real terminal. */
    void connectHere(String contact) {
        var host = AppNode.host();
        var service = host.service();

        message.setText("knocking on " + contact);
        UnlockDialog.showIfLocked(stage, service, () -> Busy.run("Knocking on " + contact, "Waiting for them to let you in.",
                () -> service.dispatch("connect", cfucli.node.Wire.request("connect", Map.of("name", contact, "waitMs", 120_000L)).get("args")),
                joined -> adoptOwn(host, joined.path("sessionId").asText("")),
                failure -> {
                    message.setText(Dialogs.reason(failure));
                    Dialogs.error(stage, "Could not connect to " + contact, Dialogs.reason(failure));
                }));
    }

    void adoptOwn(NodeHost host, String sessionId) {
        var session = host.service().viewerOf(sessionId);
        if (session == null || session.closed()) {
            dropOwn(host, sessionId);
            return;
        }
        var remote = session.remote();
        var view = new TerminalView(new ViewerTty(session), remote.columns(), remote.rows(), Fonts.remembered(host));
        var fit = new HostFit(view, session::remote, Fonts.remembered(host));
        var own = new OwnView(session, view, fit);
        var conn = host.node() + "#" + sessionId;
        session.snapshot(view::screen);
        session.onChange(() -> Platform.runLater(() -> {
            if (session.closed()) dropOwn(host, sessionId);
            else if (owns.get(sessionId) == own) {
                fit.soon();
                if (session.remote().known() && !own.sized) {
                    own.sized = true;
                    if (conn.equals(outer)) matchHost();
                }
                if (isConn() && outer.equals(conn)) render();
            }
        }));
        owns.put(sessionId, own);
        message.setText("connected");
        outer = conn;
        inner = "term";
        stage.show();
        stage.toFront();
        refresh();
        render();
        view.focus();
    }

    /** The session ended or never came: its tab goes, the node (the app's own) and its other sessions stay. */
    void dropOwn(NodeHost host, String sessionId) {
        var own = owns.remove(sessionId);
        shellKeys = false;
        if (own != null) {
            try {
                own.view.close();
            } catch (RuntimeException ignored) {
            }
        }
        try {
            if (own != null) host.service().dispatch("end", cfucli.node.Wire.request("end", Map.of("session", sessionId)).get("args"));
        } catch (RuntimeException ignored) {
        }
        if (isConn() && outer.equals(host.node() + "#" + sessionId)) outer = "home";
        refresh();
        render();
        var later = new PauseTransition(javafx.util.Duration.millis(1500));
        later.setOnFinished(x -> refresh());
        later.play();
    }

    /** F9: shares this machine as a tab on the app's own node (an app with no node of its own still opens a window). */
    void share() {
        var main = AppNode.host();
        if (main == null) {
            spawn("--host");
            return;
        }
        var service = main.service();
        UnlockDialog.showIfLocked(stage, service, () -> Busy.run("Sharing this machine", "Starting a shell and announcing it.",
                () -> service.dispatch("host", cfucli.node.Wire.request("host", Map.of()).get("args")),
                started -> adoptOwnHost(main, started.path("sessionId").asText("")),
                failure -> {
                    message.setText(Dialogs.reason(failure));
                    Dialogs.error(stage, "Could not share this machine", Dialogs.reason(failure));
                }));
    }

    void adoptOwnHost(NodeHost host, String sessionId) {
        var hs = host.service().hostOf(sessionId);
        if (hs == null) return;
        var view = new TerminalView(new HostTty(hs), hs.columns(), hs.rows(), Fonts.remembered(host));
        var own = new OwnView(hs, view);
        var conn = host.node() + "#" + sessionId;
        hs.snapshot(view::screen);
        hs.onChange(() -> Platform.runLater(() -> {
            if (owns.get(sessionId) == own && isConn() && outer.equals(conn)) render();
        }));
        owns.put(sessionId, own);
        message.setText("sharing - copy the invite and send it to whoever is joining");
        outer = conn;
        inner = "term";
        stage.show();
        stage.toFront();
        refresh();
        render();
        view.focus();
    }

    /** A hosted session whose node no longer lists it ended (expiry, End elsewhere): its tab goes. */
    void pruneHosted(Snapshot s) {
        var main = AppNode.host();
        if (main == null || s.nodes().isEmpty()) return;
        var live = new HashSet<String>();
        for (var n : s.nodes()) live.add(String.valueOf(n.sessionId()));
        for (var e : List.copyOf(owns.entrySet())) {
            if (e.getValue().hosted != null && !live.contains(e.getKey())) dropOwn(main, e.getKey());
        }
    }

    /** The shell this machine shares, as a tab: the real terminal, the invite and the two switches over it. */
    Node hostedTerminal(OwnView own) {
        var box = content();
        var hs = own.hosted;
        var invite = button(FKey.COPY_INVITE.on("Copy invite"), true, () -> {
            Ui.copy(cfucli.relay.Invite.format(hs.sessionId(), hs.password()));
            message.setText(hs.localOnly() ? "copied - but this console is local-only" : "invite copied - send it to whoever is joining");
        });
        var lock = button(FKey.LOCK.on(hs.locked() ? "Unlock remote" : "Lock remote"), false, () -> {
            hs.locked(!hs.locked());
            render();
        });
        var viewOnly = button(hs.viewOnly() ? "Allow typing" : "View only", false, () -> {
            hs.viewOnly(!hs.viewOnly());
            render();
        });
        var head = new HBox(12, h1("Sharing this machine"), grow(new Region()), invite, lock, viewOnly,
                button(FKey.SHELL_KEYS.on(shellKeys ? "Keys back from the shell" : "Keys to the shell"), shellKeys, () -> shellKeys(!shellKeys)));
        head.setAlignment(Pos.CENTER_LEFT);
        var pane = own.view.pane();
        VBox.setVgrow(pane, Priority.ALWAYS);
        box.getChildren().addAll(head,
                sub(hs.pty().command() + "  ·  session " + cfucli.relay.Ids.prettySessionId(hs.sessionId()) + "  ·  "
                    + (hs.connected() ? "a viewer is connected" : "nobody connected yet")),
                pane);
        Platform.runLater(own.view::focus);
        return box;
    }

    boolean ownTerminalShowing() {
        return current() != null && inner.equals("term");
    }

    /** Sizes the window so the terminal shows the columns and rows the host reports; the host owns the geometry. */
    void matchHost() {
        var own = current();
        if (own == null || own.session == null) return;
        var remote = own.session.remote();
        var pane = own.view.pane();
        if (!remote.known() || pane.getWidth() <= 0 || own.view.columns() <= 0 || own.view.rows() <= 0) return;
        // the cells at the person's own font size, which the fit may have shrunk while the tab was small
        var scale = own.fit == null ? 1 : own.fit.scaleToBase();
        var cellWidth = pane.getWidth() / own.view.columns() * scale;
        var cellHeight = pane.getHeight() / own.view.rows() * scale;
        var screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        var wantW = stage.getWidth() + (remote.columns() - pane.getWidth() / cellWidth) * cellWidth;
        var wantH = stage.getHeight() + (remote.rows() - pane.getHeight() / cellHeight) * cellHeight;
        // never wider or taller than the screen the window is on: the font shrinks to fit there (HostFit)
        stage.setWidth(Math.min(wantW, Math.max(600, screen.getMaxX() - Math.max(stage.getX(), screen.getMinX()))));
        stage.setHeight(Math.min(wantH, Math.max(400, screen.getMaxY() - Math.max(stage.getY(), screen.getMinY()))));
    }

    /** Whether a key event comes from the terminal widget, which then owns the keys a shell needs. */
    boolean inOwnTerminal(KeyEvent e) {
        var own = current();
        if (own == null || !(e.getTarget() instanceof Node n)) return false;
        for (Node p = n; p != null; p = p.getParent()) if (p == own.view.pane()) return true;
        return false;
    }

    // ---------------------------------------------------------------- settings

    Node settings() {
        var pages = new VBox();
        pages.getStyleClass().add("rail3");
        pages.getChildren().add(group("SETTINGS"));
        for (var p : SETTINGS_PAGES) {
            var t = new HBox(new Label(p));
            t.getStyleClass().add("tab-item");
            if (p.equals(settingsPage)) t.getStyleClass().add("sel");
            t.setOnMouseClicked(e -> {
                settingsPage = p;
                render();
                keepKeys();
            });
            pages.getChildren().add(t);
        }
        var page = switch (settingsPage) {
            case "Relays" -> relays();
            case "Window" -> windowPage();
            case "Updates" -> updates();
            default -> account();
        };
        var box = new HBox(pages, page);
        HBox.setHgrow(page, Priority.ALWAYS);
        return box;
    }

    Node account() {
        var box = content();
        box.getChildren().add(h1("Account"));
        var form = form();
        var who = snap.signedInAs();
        form.addRow(0, dim("Signed in as"), who == null
                ? row(10, warn("not signed in"), button("Sign in with Google", true, this::signIn))
                : row(10, avatar(who, text(snap.status(), "picture")), new Label(who), button("Switch user", false, this::switchUser),
                        button("Sign out", false, this::signOut)));
        form.addRow(1, dim("My picture"), row(10, avatar(who == null ? "?" : who, text(snap.status(), "picture")),
                sub("from your Google account, at sign-in"), who == null ? new Label("") : button("Refresh picture", false, this::switchUser)));
        form.addRow(2, dim("Passphrase"), row(10, button("Change passphrase…", false, this::changePassphrase),
                sub("the one that locks your sign-in, contacts and approvals")));
        var s = cfucli.relay.SettingsStore.load();
        var label = new TextField(Objects.toString(s.machineLabel(), ""));
        label.setPromptText("none: contacts see no machine name (a code name is fine)");
        label.setMaxWidth(380);
        label.setOnAction(e -> {
            cfucli.relay.SettingsStore.update(x -> x.machineLabel(label.getText().isBlank() ? null : label.getText().strip()));
            message.setText("machine name saved: contacts see it within a minute");
        });
        form.addRow(3, dim("Machine name"), row(10, label, sub("shown to people who pinned this machine; Enter saves")));
        var share = new CheckBox("show my name and Google picture to my contacts");
        share.setSelected(!Boolean.FALSE.equals(s.shareProfile()));
        share.setOnAction(e -> cfucli.relay.SettingsStore.update(x -> x.shareProfile(share.isSelected())));
        form.addRow(4, dim("Profile"), share);
        var vk = snap.vault();
        var key = vk == null ? null : text(vk, "publicKey");
        var keyRow = key == null
                ? note("Unlock cfucli to see this machine's key.")
                : row(10, mono(Objects.toString(text(vk, "fingerprint"), "")), button("Copy key", false, () -> {
                    Ui.copy(key);
                    message.setText("machine key copied");
                }), button("Save contact card…", false, this::saveCard));
        form.addRow(5, dim("Machine key"), keyRow);
        form.addRow(6, dim("This machine's node"), mono(snap.queryNode() == null ? "(none running)" : snap.queryNode()));
        box.getChildren().add(form);
        return box;
    }

    Node relays() {
        var s = cfucli.relay.SettingsStore.load();
        var box = content();
        box.getChildren().add(h1("Relays"));
        box.getChildren().add(sub("Tried in this order. If My own relay is not set, the default relay is main."));
        var own = rcard("1. My own relay", s.ownRelay() == null ? "not set" : "main");
        var f1 = form();
        f1.addRow(0, dim("URL"), field(s.ownRelay() == null ? "(not set - cfucli relay own)" : s.ownRelay(), false));
        own.getChildren().add(f1);
        var def = rcard("2. Default cfucli relay (Cloudflare)", s.ownRelay() == null ? "main" : "fallback");
        var f2 = form();
        f2.addRow(0, dim("Policy"), new Label(Objects.toString(s.relayPolicy(), "AUTO")));
        f2.addRow(1, dim("Today"), new Label(snap.usage() == null || text(snap.usage(), "status") == null ? "shown once this machine is signed in" : text(snap.usage(), "status")));
        f2.addRow(2, dim("File cap"), new Label(Optional.ofNullable(s.relayFileCapMb()).orElse(5) + " MB"));
        def.getChildren().add(f2);
        var up = rcard("3. Upstash relay", s.restUrl() == null ? "not set" : "fallback");
        var f3 = form();
        f3.addRow(0, dim("REST URL"), secret(s.restUrl()));
        f3.addRow(1, dim("REST token"), secret(s.restToken()));
        var export = button("Export Upstash file…", false, this::exportUpstash);
        export.setDisable(s.restUrl() == null);
        f3.addRow(2, new Label(""), row(10, export,
                button("Import…", false, this::importUpstash)));
        up.getChildren().add(f3);
        box.getChildren().add(scroll(new VBox(10, own, def, up)));
        return box;
    }

    Node windowPage() {
        var s = cfucli.relay.SettingsStore.load();
        var box = content();
        box.getChildren().add(h1("Window"));
        var form = form();
        var cap = new Spinner<Integer>(1, 1000, Optional.ofNullable(s.agenticTabs()).orElse(100), 10);
        cap.setEditable(true);
        cap.setPrefWidth(110);
        cap.valueProperty().addListener((o, was, is) -> cfucli.relay.SettingsStore.update(x -> x.agenticTabs(is)));
        form.addRow(0, dim("Agentic traffic tabs"), cap);
        var explain = note("Agentic traffic is what an AI sends and receives over a connection without typing it into the terminal: "
                + "commands it runs, files it moves, checks it makes. None of it is hidden from you here. cfucli keeps all of it; "
                + "this number only sets how many of the newest show as tabs.");
        explain.setMaxWidth(560);
        form.addRow(1, new Label(""), explain);
        box.getChildren().add(form);
        return box;
    }

    Node updates() {
        var box = content();
        box.getChildren().add(h1("Updates"));
        var form = form();
        form.addRow(0, dim("This version"), new Label("cfucli " + version()));
        form.addRow(1, dim("Update"), button(FKey.UPDATE.on("Update cfucli"), false, this::checkUpdates));
        box.getChildren().add(form);
        return box;
    }

    // ---------------------------------------------------------------- approvals

    Node approvals() {
        var box = content();
        box.getChildren().add(h1("Approvals and leases"));
        box.getChildren().add(bold("Given here"));
        box.getChildren().add(sub("contacts who may connect to this machine without asking"));
        if (snap.approvalsError() != null) {
            box.getChildren().add(note(LOCKED.equals(snap.approvalsError()) ? "Locked: unlock cfucli with your passphrase to see them."
                    : "Locked: " + snap.approvalsError()));
            box.getChildren().add(row(10, button("Unlock…", false, this::unlockDialog)));
        } else if (snap.approvals() == null || snap.approvals().path("approvals").isEmpty()) {
            box.getChildren().add(note(snap.queryNode() == null ? "No node is running." : "Nobody has a lease or a standing approval here."));
        } else {
            var grid = form();
            grid.addRow(0, dim("Who"), dim("Given"), dim("Ends"), dim("Time left"), new Label(""));
            var r = 1;
            for (var a : snap.approvals().path("approvals")) {
                var name = text(a, "name");
                var until = text(a, "until");
                var ended = a.path("expired").asBoolean(false);
                var ends = stamp(until) + (ended ? " (ended)" : "");
                var left = new Label(ended ? "ended" : timeLeft(until));
                if (a.path("nudge").asBoolean(false) || ended) left.getStyleClass().add("warn");
                var extendBtn = button("Extend", a.path("nudge").asBoolean(false) && nudgedLeases().get(0) == a, () -> extend(name));
                grid.addRow(r++, new Label(name), new Label(stamp(text(a, "granted"))), new Label(ends), left,
                        row(8, extendBtn, button("Withdraw", false, () -> revoke(name)).also("d")));
            }
            box.getChildren().add(grid);
        }
        box.getChildren().add(bold("Programs on this machine"));
        box.getChildren().add(sub("leases the node gave local programs (the cfucli command, scripts); read-only"));
        var local = snap.leases() == null ? null : snap.leases().path("leases");
        if (local == null || local.isEmpty()) box.getChildren().add(note("No program holds a lease right now."));
        else {
            var g = form();
            g.addRow(0, dim("Access"), dim("Program"), dim("Ends"), dim("Time left"));
            var i = 1;
            // the program and its anchor by name (the full paths in the tooltip): a java path filled the row and cut the rest
            for (var l : local) {
                var program = new Label(fileName(text(l, "client")) + "  under " + fileName(text(l, "anchor")));
                program.setTooltip(new Tooltip(text(l, "client") + "\nanchored at " + text(l, "anchor") + " (pid " + text(l, "anchorPid") + ")"
                        + (text(l, "detail") == null || text(l, "detail").isBlank() ? "" : "\nasked for by " + text(l, "detail"))));
                g.addRow(i++, new Label(Objects.toString(text(l, "tier"), "").toLowerCase()), program,
                        new Label(stamp(text(l, "expiresAt"))), new Label(timeLeft(text(l, "expiresAt"))));
            }
            box.getChildren().add(g);
        }
        return box;
    }

    // ---------------------------------------------------------------- connection

    Node connection() {
        var card = snap.node(outer).orElse(null);
        var tabs = new VBox();
        tabs.getStyleClass().add("rail2");
        var ti = new Label("C:\\>");
        ti.getStyleClass().add("tico");
        tabs.getChildren().add(innerTab("term", ti, "Human-visible terminal", card == null || card.shell() == null ? null : card.shell()));
        var jobs = conn.jobs();
        var count = jobs == null ? 0 : jobs.size();
        // Agentic activity: one row that is a tab (the summary) and the heading of the group of every
        // exchange below it, newest first, which folds and unfolds like a group of tabs in Tabs.
        var ai = new Label("✳");
        ai.getStyleClass().add("aiq");
        var chevron = new Label(activityOpen ? "▾" : "▸");
        chevron.getStyleClass().add("chev");
        chevron.setOnMouseClicked(e -> {
            activityOpen = !activityOpen;
            e.consume();
            render();
        });
        var head = innerTab("act", ai, "Agentic activity", "newest first · " + count + " shown (all kept)");
        head.getChildren().add(grow(new Region()));
        head.getChildren().add(chevron);
        tabs.getChildren().add(head);
        var list = new VBox();
        if (jobs != null && activityOpen) {
            for (var j : jobs) {
                var last = j == jobs.get(jobs.size() - 1);
                var id = "job:" + text(j, "jobId");
                var item = new VBox(new Label(ellipsis(text(j, "command"), 34)), small(stamp(text(j, "startedAt")) + " · " + jobState(j)));
                item.getStyleClass().add("io-item");
                if (id.equals(inner)) item.getStyleClass().add("sel");
                item.setOnMouseClicked(e -> selectInner(id));
                HBox.setHgrow(item, Priority.ALWAYS);
                // A folder tree: a line down from the parent, and a branch to each child; the last one ends it.
                var row = new HBox(treeGutter(last), item);
                list.getChildren().add(row);
            }
        }
        var sp = scroll(list);
        VBox.setVgrow(sp, Priority.ALWAYS);
        tabs.getChildren().add(sp);

        Node body;
        if (inner.equals("term")) body = terminal(card);
        else if (inner.startsWith("job:")) body = exchange();
        else body = activity(card);
        var box = new HBox(tabs, body);
        HBox.setHgrow(body, Priority.ALWAYS);
        return box;
    }

    static Node treeGutter(boolean last) {
        var g = new Pane();
        g.setPrefWidth(26);
        g.setMinWidth(26);
        var down = new Line();
        var branch = new Line();
        down.getStyleClass().addAll("treeline", "treeline-v");
        branch.getStyleClass().addAll("treeline", "treeline-h");
        for (var l : List.of(down, branch)) l.setMouseTransparent(true);
        down.setStartX(14);
        down.setEndX(14);
        down.setStartY(0);
        branch.setStartX(14);
        branch.setEndX(26);
        g.heightProperty().addListener((o, was, h) -> {
            down.setEndY(last ? h.doubleValue() / 2 : h.doubleValue());
            branch.setStartY(h.doubleValue() / 2);
            branch.setEndY(h.doubleValue() / 2);
        });
        g.getChildren().addAll(down, branch);
        return g;
    }

    HBox innerTab(String id, Node icon, String title, String sub) {
        var text = new VBox(new Label(title));
        if (sub != null) text.getChildren().add(small(sub));
        var box = new HBox(10, icon, text);
        box.getStyleClass().add("tab-item");
        if (id.equals(inner)) box.getStyleClass().add("sel");
        box.setOnMouseClicked(e -> selectInner(id));
        return box;
    }

    /** Z: a host whose path has gone quiet is said so, with for how long, rather than left looking connected. */
    static Label silentLine(NodeCard c) {
        if (c == null || !"viewer".equals(c.role()) || !Boolean.FALSE.equals(c.pathAnswering())) return null;
        var n = c.quietSeconds() == null ? 0 : c.quietSeconds();
        var l = warn(n > 0 ? "not answering for " + n + " s - the host's path has gone quiet; this session may end by itself" : "not answering - the host's path has gone quiet");
        l.getStyleClass().add("warnline");
        return l;
    }

    Node connHeader(NodeCard c) {
        var who = c == null ? outer : connTitle(c);
        var detail = c == null ? "" : Objects.toString(c.detail(), "");
        var head = new HBox(12, avatar(who), new VBox(h1(who), sub(detail)), grow(new Region()), RecordControl.buttons(c, message::setText, this::refresh),
                button("Open its window", false, this::showSessionWindow), button(FKey.END.on("End session"), false, this::endSession).also("d"));
        head.setAlignment(Pos.CENTER_LEFT);
        var silent = silentLine(c);
        return silent == null ? head : new VBox(8, head, silent);
    }

    Node activity(NodeCard c) {
        var box = content();
        box.getChildren().add(connHeader(c));
        if (conn.error() != null) box.getChildren().add(note(conn.error()));
        var rows = new VBox();
        if (conn.jobs() == null || conn.jobs().isEmpty()) rows.getChildren().add(note("Nothing has run in this session yet. Every command an AI or a person runs through cfucli shows up here."));
        else for (var j : conn.jobs()) {
            var who = Objects.toString(text(j, "origin"), "");
            var tag = new Label(originLabel(who));
            tag.getStyleClass().addAll("tag", originClass(who));
            tag.setMinWidth(80);
            var what = new Label("ran " + ellipsis(text(j, "command"), 60));
            what.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(what, Priority.ALWAYS);
            var res = new Label(jobState(j));
            res.setMinWidth(Region.USE_PREF_SIZE);
            res.getStyleClass().add(Objects.equals(j.path("exitCode").isNull() ? null : j.path("exitCode").asInt(), 0) ? "ok" : "sub");
            var go = new Label("›");
            go.getStyleClass().add("link");
            var tm = new Label(stamp(text(j, "startedAt")));
            tm.getStyleClass().add("tm");
            var ev = new HBox(12, tm, tag, what, res, go);
            ev.getStyleClass().add("ev");
            var id = "job:" + text(j, "jobId");
            ev.setOnMouseClicked(e -> selectInner(id));
            rows.getChildren().add(ev);
        }
        box.getChildren().add(scroll(rows));
        return box;
    }

    /** The real terminal (jeditermfx), the same widget the session window uses, as the body of the tab. */
    Node ownTerminal(NodeCard c) {
        var box = content();
        var own = current();
        if (own.hosted != null) return hostedTerminal(own);
        var remote = own.session.remote();
        var head = new HBox(12, h1("Human-visible terminal"), sub(c == null || c.shell() == null ? "" : c.shell()), grow(new Region()),
                button(FKey.MATCH_HOST.on("Match host size"), false, this::matchHost),
                button(FKey.SHELL_KEYS.on(shellKeys ? "Keys back from the shell" : "Keys to the shell"), shellKeys, () -> shellKeys(!shellKeys)));
        head.setAlignment(Pos.CENTER_LEFT);
        var pane = own.view.pane();
        VBox.setVgrow(pane, Priority.ALWAYS);
        box.getChildren().addAll(head,
                sub((remote.hostName() == null ? "the host" : remote.hostName()) + "  ·  " + remote.columns() + "x" + remote.rows()
                    + (remote.viewOnly() ? "  ·  view only, you cannot type" : "")),
                pane);
        Platform.runLater(own.view::focus);
        return box;
    }

    Node terminal(NodeCard c) {
        if (current() != null) return ownTerminal(c);
        var box = content();
        var head = new HBox(12, h1("Human-visible terminal"), sub(c == null || c.shell() == null ? "" : c.shell()), grow(new Region()),
                button("Open its window to type", true, this::showSessionWindow));
        head.setAlignment(Pos.CENTER_LEFT);
        var area = new TextArea(conn.terminal());
        area.setEditable(false);
        area.setWrapText(true);
        area.getStyleClass().add("termtext");
        VBox.setVgrow(area, Priority.ALWAYS);
        Platform.runLater(() -> area.setScrollTop(Double.MAX_VALUE));
        box.getChildren().addAll(head, sub("The last lines of the shell, as the session recorded them. Typing happens in the session's own window."), area);
        return box;
    }

    Node exchange() {
        var box = content();
        var j = conn.job();
        if (j == null) {
            box.getChildren().add(note(conn.error() != null ? conn.error() : "Loading…"));
            return box;
        }
        var who = Objects.toString(text(j, "origin"), "");
        var tag = new Label(originLabel(who));
        tag.getStyleClass().addAll("tag", originClass(who));
        var head = new HBox(12, tag, new VBox(h1("exec · " + ellipsis(text(j, "command"), 50)),
                sub("started " + stamp(text(j, "startedAt")) + " · " + jobState(j) + (text(j, "cwd") == null ? "" : " · in " + text(j, "cwd")))));
        head.setAlignment(Pos.CENTER_LEFT);
        var out = Objects.toString(text(j, "stdout"), "");
        var err = Objects.toString(text(j, "stderr"), "");
        // Wraps long lines, and tells what was typed, what came out and what went wrong apart by colour.
        var flow = new TextFlow();
        flow.getStyleClass().add("termflow");
        flow.getChildren().add(run("→ " + text(j, "command") + "\n\n", "term-in"));
        if (!out.isEmpty()) flow.getChildren().add(run(out.endsWith("\n") || err.isEmpty() ? out : out + "\n", "term-out"));
        if (!err.isEmpty()) flow.getChildren().add(run(err, "term-err"));
        if (out.isEmpty() && err.isEmpty()) flow.getChildren().add(run("(no output)", "term-dim"));
        var holder = new ScrollPane(flow);
        holder.setFitToWidth(true);
        holder.getStyleClass().add("termscroll");
        VBox.setVgrow(holder, Priority.ALWAYS);
        var copy = button("Copy output", false, () -> {
            var c = new javafx.scene.input.ClipboardContent();
            c.putString(out + err);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            message.setText("copied");
        });
        head.getChildren().addAll(grow(new Region()), copy);
        box.getChildren().addAll(head, holder);
        return box;
    }

    static Text run(String s, String cls) {
        var t = new Text(s);
        t.getStyleClass().addAll("termrun", cls);
        return t;
    }

    static String originLabel(String origin) {
        if (origin == null || origin.isBlank()) return "?";
        var o = origin.toLowerCase();
        if (o.contains("cli") || o.contains("agent") || o.contains("remote")) return "✳ AI";
        if (o.contains("shell") || o.contains("human") || o.contains("keys")) return "person";
        return origin;
    }

    static String originClass(String origin) {
        var l = originLabel(origin);
        return l.contains("AI") ? "ai" : l.equals("person") ? "hu" : "ctl";
    }

    static String jobState(JsonNode j) {
        if (j.path("exitCode").isNull() || j.path("exitCode").isMissingNode())
            return Objects.toString(text(j, "state"), "running");
        var ms = j.path("millis").asLong(-1);
        return "exit " + j.path("exitCode").asInt() + (ms >= 0 ? " · " + (ms < 1000 ? ms + " ms" : (ms / 1000) + " s") : "");
    }

    // ---------------------------------------------------------------- actions

    void showSessionWindow() {
        call(outer, "show", "opened its window");
    }

    void endSession() {
        endSession(outer, false);
    }

    /** Ends the session of that node, after asking unless it was already confirmed. */
    void endSession(String node, boolean confirmed) {
        var own = owns.get(String.valueOf(sessionOf(node)));
        // leaving a session you joined needs no question (the far shell keeps running); ending one you share asks (PRP 001C)
        if (!confirmed && (own == null || own.hosted != null)) {
            var sharing = own != null;
            var answer = Dialogs.choose(stage, sharing ? "End sharing?" : "End this session?",
                    sharing ? "Ending stops the sharing and locks any viewer out. The shell closes with it."
                            : "Ending the session closes the connection. The shell on the far machine keeps running.",
                    List.of(sharing ? "Keep sharing" : "Keep it", sharing ? "End sharing" : "End the session"), Icons.TRAY_ACCENT);
            if (answer != 1) return;
        }
        call(node, "end", "session ended");
    }

    void call(String node, String verb, String said) {
        Thread.ofPlatform().daemon().start(() -> {
            String msg;
            try {
                var r = nodeCall.apply(node, verb);
                msg = r != null && r.path("window").isBoolean() && !r.path("window").asBoolean()
                        ? r.path("detail").asText("that node has no window")
                        : r != null && r.path("ended").isBoolean() && !r.path("ended").asBoolean() ? r.path("detail").asText(said) : said;
            } catch (RuntimeException e) {
                msg = Dialogs.reason(e);
            }
            var m = msg;
            Platform.runLater(() -> {
                message.setText(m);
                refreshAfter.run();
            });
        });
    }

    /** The node this window is let in to, which hands its open vault to a window this one starts (or to a node in this
     *  process) instead of the passphrase being asked again. Null when this window is not let in. */
    NodeInfo handoverFrom() {
        var q = snap.queryNode();
        return q == null || snap.vaultLocked() || snap.windowNotTrusted() ? null : NodeInfo.read(q).filter(NodeInfo::processAlive).orElse(null);
    }

    void spawn(String... args) {
        try {
            var all = new ArrayList<>(List.of(args));
            all.addAll(List.of("--node", NodeHost.freeName(AppArgs.DEFAULT_NODE)));
            var started = Relaunch.spawn(handoverFrom(), all.toArray(String[]::new));
            message.setText("starting a new window");
            // a window that dies at once (a command the exe did not understand) must not vanish without a word
            Thread.ofVirtual().start(() -> {
                try {
                    if (started.waitFor(8, java.util.concurrent.TimeUnit.SECONDS) && started.exitValue() != 0)
                        Platform.runLater(() -> message.setText("the new window did not start (exit " + started.exitValue() + ")"));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        } catch (RuntimeException e) {
            message.setText(Dialogs.reason(e));
        }
    }

    // ---------------------------------------------------------------- dialogs and account actions
    // Everything the window does that needs a passphrase, a browser or a form is a dialog of the
    // window itself (user, 2026-12-05): no console, no terminal, nothing to type elsewhere.

    /** Asks the passphrase in a small window of its own, then hands it over. */
    Stage askPassphrase(String title, String why, Consumer<String> ok) {
        return askPassphrase(title, why, (p, field) -> ok.accept(p));
    }

    /** Only this computer's own keys and clicks commit it (Physical); {@code ok} also gets the field, so a caller whose
     *  node then finds the passphrase right can start presence with it (CfuPresence.typed). */
    Stage askPassphrase(String title, String why, BiConsumer<String, SecretField> ok) {
        var dlg = new Stage();
        dlg.setResizable(false);
        if (stage.isShowing()) {
            dlg.initOwner(stage);
            dlg.initModality(javafx.stage.Modality.WINDOW_MODAL);
        }
        dlg.setTitle("cfucli");
        var field = Secrets.field("");
        field.setPromptText("passphrase");
        var go = button("Enter  OK", true, () -> {});
        var cancel = button("Esc  Cancel", false, dlg::close);
        Runnable submit = () -> {
            var p = field.getText();
            if (p.isEmpty()) return;
            dlg.close();
            ok.accept(p, field);
        };
        go.setOnAction(e -> {
            if (Physical.byHand(e)) submit.run();
        });
        Secrets.onEnter(field, () -> submit.run());
        var box = new VBox(10, h3(title), note(why), field, row(10, go, cancel));
        box.getStyleClass().add("dlgwin");
        var scene = Physical.guard(new Scene(box, 460, 210));
        scene.getStylesheets().add(MainWindow.class.getResource("/cfucli/app/window.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                dlg.close();
            }
        });
        dlg.setScene(scene);
        dlg.setOnShown(e -> {
            DarkTitleBar.apply(dlg);
            field.requestFocus();
        });
        dlg.show();
        return dlg;
    }

    /** Runs a node call off the screen thread and says how it went. */
    void act(String doing, Supplier<String> work) {
        message.setText(doing + "…");
        Thread.ofPlatform().daemon().start(() -> {
            String said;
            try {
                said = work.get();
            } catch (RuntimeException e) {
                said = null;
                var why = Dialogs.reason(e);
                Platform.runLater(() -> {
                    message.setText(why);
                    Dialogs.error(stage, doing + " did not work", why);
                });
            }
            var ok = said;
            if (ok != null) Platform.runLater(() -> {
                message.setText(ok);
                refresh();
            });
        });
    }

    String node() {
        var n = snap.queryNode();
        if (n == null) throw new IllegalStateException("no cfucli node is running yet");
        return n;
    }

    void unlockDialog() {
        askPassphrase("Unlock cfucli", "Your sign-in, contacts and approvals are kept locked under your passphrase.", (p, field) ->
                act("Unlocking", () -> {
                    link(node()).call("unlock", Map.of("passphrase", p, "create", false), CALL);
                    Platform.runLater(() -> CfuPresence.typed(field));
                    approverLinks.kick();
                    return "unlocked";
                }));
    }

    /** The app takes the home's node again (after the node it found was stopped, or its start failed). */
    void startNode() {
        act("Starting the node", () -> {
            AppNode.host = AppNode.take();
            startFailure = AppNode.problem;
            if (AppNode.host == null) throw new IllegalStateException(Objects.toString(AppNode.problem, "the node did not start"));
            Platform.runLater(() -> CfuCliApp.wire(this));
            return "node started";
        });
    }

    /** The node the window talks to: straight into this process for the app's own, over the pipe for any other. */
    static cfucli.node.NodeLink link(String node) {
        var h = AppNode.host();
        var name = nodeOf(node);
        var sid = sessionOf(node);
        cfucli.node.NodeLink base = h != null && h.node().equals(name) ? new InProcessNode(h.service()) : new ForeignNodeGuard(name, new NodeClient(name).asWindow());
        return sid == null ? base : new SessionLink(base, sid);
    }

    /** Google sign-in: the browser opens, the passphrase (asked first, here) keeps the result in the vault. */
    void signIn() {
        // Nothing is asked here: the vault is open (an open vault keeps the sign-in without the
        // passphrase again), or the passphrase screen over the window is showing and comes first.
        if (snap.vault() != null && (!snap.vault().path("exists").asBoolean(true) || snap.vaultLocked())) {
            message.setText("set up or unlock cfucli first");
            return;
        }
        var q = node();
        message.setText("Finish signing in in the browser…");
        Thread.ofPlatform().daemon().start(() -> {
            try {
                var client = link(q);
                var base = cfucli.relay.Rendezvous.resolve(cfucli.relay.SettingsStore.load()).map(cfucli.relay.RendezvousAddress::url)
                        .orElseThrow(() -> new IllegalStateException("no cfucli relay is configured or live yet"));
                var si = new cfucli.relay.SignIn(base);
                var link = si.start(null, computerName());
                if (!cfucli.relay.SignIn.openBrowser(link)) Platform.runLater(() -> message.setText("open this link to sign in: " + link));
                var account = si.await(java.time.Duration.ofMinutes(10));
                var save = new LinkedHashMap<String, Object>(Map.of("do", "save"));
                for (var fld : cfucli.relay.Account.FIELDS) {
                    var v = account.getPropertyByName(fld.name());
                    if (v != null) save.put(fld.name(), v.toString());
                }
                client.call("account", save, java.time.Duration.ofMinutes(1));
                cfucli.relay.SettingsStore.update(x -> x.presenceAvailable(true));
                Platform.runLater(() -> {
                    message.setText("signed in as " + account.email());
                    refresh();
                });
            } catch (RuntimeException e) {
                var why = Dialogs.reason(e);
                Platform.runLater(() -> {
                    message.setText(why);
                    Dialogs.error(stage, "Signing in did not work", why);
                });
            }
        });
    }

    void switchUser() {
        signOutThen(this::signIn);
    }

    void signOut() {
        signOutThen(() -> {});
    }

    void signOutThen(Runnable next) {
        var q = node();
        act("Signing out", () -> {
            var c = link(q);
            try {
                c.call("dir", Map.of("op", "signOut"), java.time.Duration.ofSeconds(30));
            } catch (RuntimeException ignored) {
                // the relay was not told; the sign-in is removed from this machine anyway
            }
            c.call("account", Map.of("do", "forget"), CALL);
            cfucli.relay.SettingsStore.update(x -> x.presenceAvailable(false));
            Platform.runLater(next);
            return "signed out";
        });
    }

    static String computerName() {
        var n = System.getenv(System.getProperty("os.name").toLowerCase().contains("win") ? "COMPUTERNAME" : "HOSTNAME");
        if (n == null || n.isBlank()) {
            try {
                n = InetAddress.getLocalHost().getHostName();
            } catch (IOException e) {
                n = "computer";
            }
        }
        return n.toLowerCase();
    }

    /** A contact card: who this machine is, as a small file to give to people (save it in a shared folder or send it). */
    void saveCard() {
        var vk = snap.vault();
        var key = vk == null ? null : text(vk, "publicKey");
        if (key == null) {
            message.setText("unlock cfucli first");
            return;
        }
        var s = cfucli.relay.SettingsStore.load();
        var who = s.identityName() != null && !s.identityName().isBlank() ? s.identityName().strip()
                : snap.signedInAs() == null ? computerName() : snap.signedInAs().split("@")[0];
        var chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save my contact card");
        chooser.setInitialFileName(who + ".cfucli-contact");
        var file = chooser.showSaveDialog(stage);
        if (file == null) return;
        var card = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        card.put("cfucliContact", 1).put("name", who).put("machine", Optional.ofNullable(s.machineLabel()).filter(x -> !x.isBlank()).orElse(computerName()))
                .put("key", key).put("fingerprint", Objects.toString(text(vk, "fingerprint"), ""));
        try {
            Files.writeString(file.toPath(), card.toPrettyString(), StandardCharsets.UTF_8);
            message.setText("saved " + file.getName() + " - give it to the people who should be able to add you");
        } catch (IOException e) {
            message.setText("could not write " + file + ": " + e.getMessage());
        }
    }

    /** A contact: a name and the other machine's key, pinned under the passphrase. */
    void addContact() {
        var dlg = new Stage();
        dlg.setResizable(false);
        if (stage.isShowing()) {
            dlg.initOwner(stage);
            dlg.initModality(javafx.stage.Modality.WINDOW_MODAL);
        }
        dlg.setTitle("cfucli");
        var note = note("Pin the machine key of someone you know: load their contact card, or paste their key. Compare the fingerprint with them afterwards.");
        var name = new TextField();
        name.setPromptText("name, for example Ben");
        var key = new TextArea();
        key.setPromptText("their machine key: they find it in Settings, Account, \"Machine key\" (Copy key)");
        key.setPrefRowCount(3);
        key.setWrapText(true);
        var pass = Secrets.field("");
        pass.setPromptText("your passphrase");
        var lease = new ComboBox<String>();
        lease.getItems().add("Ask me each time");
        for (var d : ContactPrompt.TIMES) lease.getItems().add("Let them in without asking: " + ContactPrompt.name(d));
        lease.getSelectionModel().select(1 + ContactPrompt.FIRST);
        lease.setMaxWidth(Double.MAX_VALUE);
        var load = button("Load a contact card…", false, () -> {
            var chooser = new javafx.stage.FileChooser();
            chooser.setTitle("Open a contact card");
            var file = chooser.showOpenDialog(dlg);
            if (file == null) return;
            try {
                var card = new com.fasterxml.jackson.databind.ObjectMapper().readTree(Files.readString(file.toPath(), StandardCharsets.UTF_8));
                if (card.path("key").asText("").isBlank()) throw new IOException("that file has no key in it");
                name.setText(card.path("name").asText(""));
                key.setText(card.path("key").asText());
                note.setText("Loaded " + card.path("name").asText("") + (card.path("machine").asText("").isBlank() ? "" : " (" + card.path("machine").asText() + ")")
                        + ", fingerprint " + card.path("fingerprint").asText("") + ". Compare it with them, then enter your passphrase.");
            } catch (IOException | RuntimeException e) {
                note.setText("Could not read that card: " + e.getMessage());
            }
        });
        var go = button("Enter  Add contact", true, () -> {});
        var missing = new Label("");
        missing.getStyleClass().add("warn");
        go.setOnAction(e -> {
            var lacking = name.getText().isBlank() ? "a name" : key.getText().isBlank() ? "their machine key (or load their card)"
                    : pass.getText().isEmpty() ? "your passphrase" : null;
            if (lacking != null) {
                missing.setText("Still needed: " + lacking + ".");
                return;
            }
            dlg.close();
            var n = name.getText().strip();
            var k = key.getText().strip();
            var p = pass.getText();
            var pick = lease.getSelectionModel().getSelectedIndex();
            var hours = pick < 1 ? null : ContactPrompt.TIMES.get(pick - 1).toHours() + "h";
            act("Adding " + n, () -> {
                var c = link(node());
                c.call("contact", Map.of("do", "add", "name", n, "key", k, "notes", "", "passphrase", p), CALL);
                // This window has nobody to ask when someone knocks later, so the approval is given now.
                if (hours != null) c.call("approvals", Map.of("do", "grant", "name", n, "lease", hours, "passphrase", p), CALL);
                return "added " + n + (hours == null ? "" : ", may connect without asking for " + hours) + " - compare its fingerprint with them";
            });
        });
        // Enter adds from the name and the passphrase box; in the key box it is a new line
        name.setOnAction(e -> go.fire());
        Secrets.onEnter(pass, go::fire);
        var box = new VBox(10, h3("Add a person"), note, load,
                name, key, lease, pass, missing, row(10, go, button("Esc  Cancel", false, dlg::close)));
        box.getStyleClass().add("dlgwin");
        var scene = new Scene(box, 540, 470);
        scene.getStylesheets().add(MainWindow.class.getResource("/cfucli/app/window.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                dlg.close();
            }
        });
        dlg.setScene(scene);
        dlg.setOnShown(e -> {
            DarkTitleBar.apply(dlg);
            name.requestFocus();
        });
        dlg.show();
    }

    /** Forgot passphrase (PRP 0018): the vault is put aside and the passphrase screen asks a new one. */
    void forgotPassphrase() {
        ForgotPassphrase.show(stage, snap.windowNotTrusted(),
                VaultForget::fromThisProcess,
                r -> {
                    pass1.clear();
                    pass2.clear();
                    passProblem.setText("");
                    message.setText("started again - choose a new passphrase");
                    refresh();
                });
    }

    /** The passphrase of the vault: the current one, the new one twice, judged by the same rule as a first choice. */
    void changePassphrase() {
        var dlg = new Stage();
        dlg.setResizable(false);
        if (stage.isShowing()) {
            dlg.initOwner(stage);
            dlg.initModality(javafx.stage.Modality.WINDOW_MODAL);
        }
        dlg.setTitle("cfucli");
        var old = Secrets.field("");
        old.setPromptText("current passphrase");
        var fresh = Secrets.field("");
        fresh.setPromptText("new passphrase, 6 characters or more");
        var again = Secrets.field("");
        again.setPromptText("the new one again");
        var problem = new Label("");
        problem.getStyleClass().add("warn");
        problem.setWrapText(true);
        var go = button("Enter  Change", true, () -> {});
        Runnable submit = () -> {
            if (old.getText().isEmpty()) {
                problem.setText("Type your current passphrase.");
                return;
            }
            var weak = littlejlib.weakpass.WeakPass.problem(fresh.getText(), cfucli.relay.Vault.MIN_LENGTH, "cfucli");
            if (weak.isPresent()) {
                problem.setText(weak.get());
                return;
            }
            if (!fresh.getText().equals(again.getText())) {
                problem.setText("The two new passphrases differ.");
                return;
            }
            var o = old.getText();
            var n = fresh.getText();
            dlg.close();
            act("Changing the passphrase", () -> {
                link(node()).call("vault", Map.of("do", "passphrase", "passphrase", o, "newPassphrase", n), CALL);
                return "passphrase changed - keep it safe, it cannot be recovered";
            });
        };
        go.setOnAction(e -> submit.run());
        Secrets.onEnter(old, () -> fresh.requestFocus());
        Secrets.onEnter(fresh, () -> again.requestFocus());
        Secrets.onEnter(again, () -> submit.run());
        var warn = note("There is no way to recover a forgotten passphrase. If you lose it, the unlock screen's \"Forgot passphrase\" starts again with a new vault.");
        var box = new VBox(10, h3("Change your passphrase"), warn, old, fresh, again, problem, row(10, go, button("Esc  Cancel", false, dlg::close)));
        box.getStyleClass().add("dlgwin");
        var scene = new Scene(box, 500, 350);
        scene.getStylesheets().add(MainWindow.class.getResource("/cfucli/app/window.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                dlg.close();
            }
        });
        dlg.setScene(scene);
        dlg.setOnShown(e -> {
            DarkTitleBar.apply(dlg);
            old.requestFocus();
        });
        dlg.show();
    }

    /** The leases past 90% of their time, the nearest to ending first. */
    List<JsonNode> nudgedLeases() {
        var out = new ArrayList<JsonNode>();
        if (snap.approvals() != null) snap.approvals().path("approvals").forEach(a -> {
            if (a.path("nudge").asBoolean(false)) out.add(a);
        });
        out.sort(Comparator.comparing(a -> text(a, "until")));
        return out;
    }

    static String timeLeft(String until) {
        try {
            var d = java.time.Duration.between(Instant.now(), Instant.parse(until));
            if (d.isNegative()) return "ended";
            return d.toDays() >= 2 ? d.toDays() + " days left" : d.toHours() >= 1 ? d.toHours() + " hours left" : Math.max(1, d.toMinutes()) + " minutes left";
        } catch (DateTimeParseException e) {
            return "";
        }
    }

    /** The same length again, from now (at most 365 days); asks the passphrase again like every approval. */
    void extend(String who) {
        askPassphrase("Extend " + who, "The lease for " + who + " starts over for its own length, counted from now. This asks your passphrase.", p ->
                act("Extending " + who, () -> {
                    link(node()).call("approvals", Map.of("do", "extend", "name", who, "passphrase", p), CALL);
                    return "extended " + who + " for its own length again";
                }));
    }

    void revoke(String who) {
        askPassphrase("Withdraw " + who, "Taking an approval back asks your passphrase; " + who + " will be asked again next time.", p ->
                act("Withdrawing " + who, () -> {
                    link(node()).call("approvals", Map.of("do", "revoke", "name", who, "passphrase", p), CALL);
                    return "withdrew " + who;
                }));
    }

    void importRelayFile(Path file) {
        try {
            var found = cfucli.relay.RelayBlob.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (found.isEmpty()) {
                message.setText("no REDIS_URL or UPSTASH_REDIS_REST_* line in that file");
                return;
            }
            cfucli.relay.SettingsStore.update(x -> found.forEach((k, v) -> cfucli.relay.RelayBlob.apply(x, k, v)));
            message.setText("imported " + found.size() + " setting(s); restart cfucli to use them");
            render();
        } catch (IOException e) {
            message.setText("cannot read " + file + ": " + e.getMessage());
        }
    }

    /** The cfucli update, run quietly with its words shown here. Only an installed cfucli can update itself. */
    void runUpdate() {
        var exe = Relaunch.selfExe();
        if (exe == null) {
            message.setText("this is a test copy: it is replaced by the next test build, not updated");
            return;
        }
        message.setText("checking for updates…");
        Thread.ofPlatform().daemon().start(() -> {
            String out;
            try {
                var p = new ProcessBuilder(exe.toString(), "update").redirectErrorStream(true).start();
                out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                p.waitFor();
            } catch (IOException e) {
                out = "could not run the update: " + e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            var said = out;
            Platform.runLater(() -> {
                message.setText(said.lines().reduce((x, y) -> y).orElse("done"));
                Dialogs.info(stage, "cfucli update", said);
            });
        });
    }

    /** The same lines "cfucli relay set --from" reads, so the file moves the relay to another machine. */
    void exportUpstash() {
        var s = cfucli.relay.SettingsStore.load();
        if (s.restUrl() == null) {
            message.setText("no Upstash relay is set on this machine");
            return;
        }
        var chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export the Upstash relay file");
        chooser.setInitialFileName("cfucli-upstash.env");
        var file = chooser.showSaveDialog(stage);
        if (file == null) return;
        var lines = new ArrayList<String>();
        if (s.redisUrl() != null) lines.add("REDIS_URL=" + s.redisUrl());
        lines.add("UPSTASH_REDIS_REST_URL=" + s.restUrl());
        if (s.restToken() != null) lines.add("UPSTASH_REDIS_REST_TOKEN=" + s.restToken());
        try {
            Files.writeString(file.toPath(), String.join(System.lineSeparator(), lines) + System.lineSeparator());
            message.setText("exported to " + file + " - it holds the token, keep it private");
        } catch (IOException e) {
            message.setText("could not write " + file + ": " + e.getMessage());
        }
    }

    void importUpstash() {
        var chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Import an Upstash relay file");
        var file = chooser.showOpenDialog(stage);
        if (file != null) importRelayFile(file.toPath());
    }

    void checkUpdates() {
        runUpdate();
    }

    static String version() {
        try (var in = MainWindow.class.getResourceAsStream("/cfucli/cli/version.txt")) {
            return in == null ? "(dev)" : new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            return "(dev)";
        }
    }

    // ---------------------------------------------------------------- little builders

    static VBox content() {
        var v = new VBox();
        v.setMinHeight(0);
        v.getStyleClass().add("content");
        return v;
    }

    static Label h1(String t) {
        var l = new Label(t);
        l.getStyleClass().add("h1");
        return l;
    }

    static Label sub(String t) {
        var l = new Label(t);
        l.getStyleClass().add("sub");
        return l;
    }

    static Label small(String t) {
        var l = new Label(t);
        l.getStyleClass().add("small");
        return l;
    }

    static Label dim(String t) {
        var l = new Label(t);
        l.getStyleClass().add("dim");
        return l;
    }

    static Label warn(String t) {
        var l = new Label(t);
        l.getStyleClass().add("warn");
        return l;
    }

    static Label bold(String t) {
        var l = new Label(t);
        l.getStyleClass().add("bold");
        return l;
    }

    static Label mono(String t) {
        var l = new Label(t);
        l.getStyleClass().add("mono");
        return l;
    }

    static Label note(String t) {
        var l = new Label(t);
        l.getStyleClass().add("note");
        l.setWrapText(true);
        return l;
    }

    static Label icon(String t) {
        var l = new Label(t);
        l.getStyleClass().add("ic");
        return l;
    }

    static Label group(String t) {
        var l = new Label(t);
        l.getStyleClass().add("grp");
        return l;
    }

    static Node pad(Node n) {
        var b = new VBox(n);
        b.setStyle("-fx-padding: 4 14 4 14");
        return b;
    }

    static HBox row(double gap, Node... nodes) {
        var h = new HBox(gap, nodes);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    static <T extends Region> T grow(T r) {
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    static Circle dot(String kind) {
        var c = new Circle(4.5);
        c.getStyleClass().addAll("dot", kind);
        return c;
    }

    static GridPane form() {
        var g = new GridPane();
        g.getStyleClass().add("form");
        // the labels keep their width and the values give way: at 1020 wide the labels were cut to "Si…", "Pa…" (macOS runner)
        var labels = new ColumnConstraints();
        labels.setMinWidth(Region.USE_PREF_SIZE);
        g.getColumnConstraints().add(labels);
        return g;
    }

    static VBox rcard(String title, String badge) {
        var b = new Label(badge);
        b.getStyleClass().addAll("badge", "main".equals(badge) ? "main" : "fb");
        var v = new VBox(row(10, bold(title), b));
        v.getStyleClass().add("rcard");
        return v;
    }

    static HBox field(String value, boolean ro) {
        var h = new HBox(mono(value));
        h.getStyleClass().add("inp");
        if (ro) h.getStyleClass().add("ro");
        return h;
    }

    /** Masked like a password, shown on request. */
    static HBox secret(String value) {
        if (value == null || value.isBlank()) return field("(not set)", true);
        var shown = new AtomicBoolean();
        var text = mono("•".repeat(Math.min(24, value.length())));
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        var eye = new Label("Show");
        eye.getStyleClass().add("link");
        eye.setOnMouseClicked(e -> {
            var now = !shown.get();
            shown.set(now);
            text.setText(now ? value : "•".repeat(Math.min(24, value.length())));
            eye.setText(now ? "Hide" : "Show");
        });
        var h = new HBox(10, text, eye);
        h.getStyleClass().add("inp");
        return h;
    }

    static ScrollPane scroll(Node n) {
        var s = new ScrollPane(n);
        s.setFitToWidth(true);
        s.getStyleClass().add("scroll-clear");
        VBox.setVgrow(s, Priority.ALWAYS);
        return s;
    }

    static Node placeholder(String title, String what, Node action) {
        var t = bold(title);
        var w = note(what);
        w.setMaxWidth(520);
        var v = new VBox(t, w);
        if (action != null) v.getChildren().add(action);
        v.getStyleClass().add("placeholder");
        return v;
    }

    static final class Btn extends Button {
        Btn(String text) {
            super(text);
        }

        Btn also(String cls) {
            getStyleClass().add(cls);
            return this;
        }
    }

    static Btn button(String text, boolean primary, Runnable action) {
        var b = new Btn(text);
        b.getStyleClass().add("btn");
        if (primary) b.getStyleClass().add("p");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    static final String[] AV = {"#2f81f7", "#bf4b8a", "#3fb950", "#d29922", "#8957e5", "#6e7681"};

    /** The Google picture when there is one (loaded in the background; the letter shows until it arrives). */
    static final Map<String, javafx.scene.image.Image> IMAGES = new ConcurrentHashMap<>();

    static StackPane avatar(String name, String pictureUrl) {
        var a = avatar(name);
        if (pictureUrl == null || pictureUrl.isBlank()) return a;
        var circle = (Circle) a.getChildren().get(0);
        // One Image per address for the life of the window: a redraw reuses it, so nothing flickers.
        var image = IMAGES.computeIfAbsent(pictureUrl, u -> new javafx.scene.image.Image(u, 56, 56, true, true, true));
        Runnable show = () -> {
            circle.setFill(new javafx.scene.paint.ImagePattern(image));
            if (a.getChildren().size() > 1) a.getChildren().remove(1);
        };
        if (image.getProgress() >= 1.0 && !image.isError()) show.run();
        else image.progressProperty().addListener((o, was, is) -> {
            if (is.doubleValue() >= 1.0 && !image.isError()) show.run();
        });
        return a;
    }

    static StackPane avatar(String name) {
        var letter = name == null || name.isBlank() ? "?" : name.substring(0, 1).toUpperCase();
        return avatarLetter(letter, AV[Math.floorMod(Objects.hashCode(name), AV.length)]);
    }

    static StackPane avatarLetter(String letter, String colour) {
        var c = new Circle(14, javafx.scene.paint.Color.web(colour));
        var l = new Label(letter);
        l.getStyleClass().add("av-text");
        var s = new StackPane(c, l);
        s.setMinSize(28, 28);
        s.setMaxSize(28, 28);
        return s;
    }

    static String text(JsonNode n, String field) {
        var v = n == null ? null : n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    static String stamp(String isoOrMillis) {
        if (isoOrMillis == null) return "";
        try {
            return STAMP.format(Instant.ofEpochMilli(Long.parseLong(isoOrMillis)));
        } catch (NumberFormatException e) {
            try {
                return STAMP.format(Instant.parse(isoOrMillis));
            } catch (DateTimeParseException e2) {
                return isoOrMillis;
            }
        }
    }

    /** The last part of a path, whichever slash it uses; the text itself when it is not a path ("any program ..."). */
    static String fileName(String path) {
        if (path == null) return "";
        var cut = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
        return cut < 0 ? path : path.substring(cut + 1);
    }

    static String ellipsis(String s, int max) {
        if (s == null) return "";
        var one = s.replace('\n', ' ');
        return one.length() <= max ? one : one.substring(0, max - 1) + "…";
    }
}
