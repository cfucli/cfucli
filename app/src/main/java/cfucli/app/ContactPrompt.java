package cfucli.app;

import module java.base;
import javafx.animation.*;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.stage.*;
import cfucli.node.Grant;
import leasegate.frame.SecretField;

/** A contact knocking, as screen 13 draws it: approve once (F2), approve for a time (F3, the time chosen
 *  with Up and Down), a lease kept with the passphrase, up to 365 days (F4), or refuse (Esc). Nothing
 *  lasts longer than a year. Keys are ignored for
 *  the first two seconds, so typing that was already under way cannot answer it. Silence means no, as in
 *  {@link FxConsentGate}. */
final class ContactPrompt {

    /** The times F3 offers, no passphrase: up to Grant.WITHOUT_PASSPHRASE (audit M9); FIRST (4 hours) is the one chosen
     *  when the window opens. Longer is F4, with the passphrase. */
    static final List<Duration> TIMES = List.of(Duration.ofHours(1), Duration.ofHours(4), Duration.ofHours(8));
    static final int FIRST = 1;
    /** The leases F4 offers, kept with the passphrase. */
    static final List<Duration> LEASES = List.of(Duration.ofHours(1), Duration.ofHours(4), Duration.ofHours(8), Duration.ofDays(1),
            Duration.ofDays(2), Duration.ofDays(7), Duration.ofDays(30), Duration.ofDays(90), Duration.ofDays(365));
    static final Duration DEAF = Duration.ofSeconds(2);

    final CompletableFuture<Grant> answer = new CompletableFuture<>();
    final Stage stage = new Stage();
    final long opened = System.nanoTime();
    final ComboBox<String> times = new ComboBox<>();
    final ComboBox<String> leases = new ComboBox<>();
    final SecretField pass = Secrets.field("");
    final Label hint = text("Type your passphrase, then Enter. Esc goes back.", "note");

    final boolean unverified;

    ContactPrompt(Window owner, String contact, String detail, Duration limit) {
        this(owner, contact, detail, limit, false);
    }

    /** {@code unverified}: pinned on a first meeting by email or name and never compared (audit N3). The prompt says so
     *  in red, the detail carries both keys, and only F2 (this visit) and Esc are offered: no time, no lease. */
    final String contact;

    ContactPrompt(Window owner, String contact, String detail, Duration limit, boolean unverified) {
        this.contact = contact;
        this.unverified = unverified;
        var left = new AtomicLong(limit.toSeconds());
        var countdown = text("", "note");
        var warn = text("Only allow people you know. cfucli developers will never ask to connect to you.", "warnline");
        warn.setWrapText(true);
        warn.setMaxWidth(Double.MAX_VALUE);

        for (var d : TIMES) times.getItems().add(name(d));
        times.getSelectionModel().select(FIRST);
        times.setFocusTraversable(false);

        for (var d : LEASES) leases.getItems().add(name(d));
        leases.getSelectionModel().select(FIRST);
        leases.setFocusTraversable(false);

        // each list sits in a clickable row: without this, a click to choose a time also answers
        for (var c : List.of(times, leases)) c.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_CLICKED, javafx.event.Event::consume);

        // each list sits in a clickable row: without this, a click to choose a time also answers
        for (var c : List.of(times, leases)) c.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_CLICKED, javafx.event.Event::consume);

        pass.setPromptText("your cfucli passphrase");
        Secrets.onEnter(pass, () -> decide(Grant.standing(LEASES.get(Math.max(0, leases.getSelectionModel().getSelectedIndex())),
                pass.getText().toCharArray())));
        for (var n : List.of(pass, hint)) {
            n.setVisible(false);
            n.setManaged(false);
        }

        var once = opt("F2", new VBox(text("Approve once", "bold"), text("a reconnect asks you again", "note")), false, armed(() -> decide(Grant.ONCE)));
        var forTime = new HBox(8, text("Approve for", "bold"), times);
        forTime.setAlignment(Pos.CENTER_LEFT);
        var timeNote = text("reconnects within that time need no approval; withdraw any time in Approvals and leases", "note");
        timeNote.setWrapText(true);
        var time = opt("F3", new VBox(forTime, timeNote), true, armed(() -> decide(Grant.lease(chosen()))));
        var forLease = new HBox(8, text("Lease with a password for", "bold"), leases);
        forLease.setAlignment(Pos.CENTER_LEFT);
        var standing = opt("F4", new VBox(forLease,
                text("at most 365 days; Up and Down choose; confirm with your own passphrase", "note")), false, armed(this::standing));
        var refuse = opt("Esc", text("Refuse", "bold"), false, () -> decide(Grant.DENY));

        var close = new HBox(countdown);
        close.setAlignment(Pos.CENTER_RIGHT);
        var said = text(detail, unverified ? "warnline" : "note");
        said.setWrapText(true);
        said.setMaxWidth(Double.MAX_VALUE);
        if (unverified) {
            warn.setText("Not verified. Read your key to them and have them read theirs on a call; if they differ, refuse. "
                    + "After comparing, mark them verified on Home (V) before giving more than one visit.");
            for (var n : List.of(time, standing)) {
                n.setVisible(false);
                n.setManaged(false);
            }
        }
        var box = new VBox(10, text(contact + (unverified ? " (not verified) wants to connect" : " wants to connect"), "h3"), said, warn,
                text("For how long", "bold"), once, time, standing, hint, pass, refuse, close);
        box.getStyleClass().add("dlgwin");
        var scene = Physical.guard(new Scene(box, 560, 420));
        scene.getStylesheets().add(ContactPrompt.class.getResource("/cfucli/app/window.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (pass.isVisible()) {
                if (Keys.plain(e, KeyCode.ESCAPE)) {
                    e.consume();
                    pass.clear();
                    pass.setVisible(false);
                    pass.setManaged(false);
                    hint.setVisible(false);
                    hint.setManaged(false);
                    box.requestFocus();
                } else if (Keys.plain(e, KeyCode.DOWN) || Keys.plain(e, KeyCode.UP)) {
                    e.consume();
                    leases.getSelectionModel().select(next(leases.getSelectionModel().getSelectedIndex(), e.getCode() == KeyCode.DOWN ? 1 : -1, LEASES.size()));
                }
                return;
            }
            if (System.nanoTime() - opened < DEAF.toNanos()) {
                e.consume();
                return;
            }
            if (Keys.plain(e, KeyCode.F2)) decide(Grant.ONCE);
            else if (Keys.plain(e, KeyCode.F3) && !unverified) decide(Grant.lease(chosen()));
            else if (Keys.plain(e, KeyCode.F4) && !unverified) standing();
            else if (Keys.plain(e, KeyCode.ESCAPE)) decide(Grant.DENY);
            else if (Keys.plain(e, KeyCode.DOWN)) step(1);
            else if (Keys.plain(e, KeyCode.UP)) step(-1);
            else return;
            e.consume();
        });

        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        }
        Ui.icons(stage, Icons.HOST_ACCENT);
        stage.setTitle("cfucli - let " + contact + " in?");
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> decide(Grant.DENY));
        var ticker = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> {
            var n = left.decrementAndGet();
            countdown.setText(closing(n));
            if (n <= 0) decide(Grant.DENY);
        }));
        ticker.setCycleCount(Animation.INDEFINITE);
        countdown.setText(closing(left.get()));
        ticker.play();
        stage.setOnHidden(e -> {
            ticker.stop();
            answer.complete(Grant.DENY);
        });
        stage.setOnShown(e -> DarkTitleBar.apply(stage));
        // with no window to sit on it must not open behind whatever the person is doing
        if (owner == null) stage.setAlwaysOnTop(true);
        stage.show();
    }

    /** A click is held off for the first moments just as a key is. */
    Runnable armed(Runnable r) {
        return () -> {
            if (System.nanoTime() - opened >= DEAF.toNanos()) r.run();
        };
    }

    Duration chosen() {
        return TIMES.get(Math.max(0, times.getSelectionModel().getSelectedIndex()));
    }

    void step(int by) {
        times.getSelectionModel().select(next(times.getSelectionModel().getSelectedIndex(), by, TIMES.size()));
    }

    /** Up and Down stop at the ends: Up from the shortest wrapped round to the longest (audit M9). */
    static int next(int at, int by, int size) {
        return Math.clamp(at + by, 0, size - 1);
    }

    void standing() {
        pass.setVisible(true);
        pass.setManaged(true);
        hint.setVisible(true);
        hint.setManaged(true);
        pass.requestFocus();
        stage.sizeToScene();
    }

    void decide(Grant g) {
        // a kept lease (F4) already carries the passphrase
        if (g.allowed() && !g.standing() && !Physical.confirmed("let " + contact + " in", contact + " gets a shell on this machine.")) return;
        answer.complete(g);
        stage.close();
    }

    static String closing(long seconds) {
        var s = Math.max(0, seconds);
        return "closes in " + s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60 + " and refuses if nobody answers";
    }

    static String name(Duration d) {
        if (d.toDays() == 7) return "1 week";
        if (d.toDays() == 1) return "1 day";
        if (d.toDays() >= 2) return d.toDays() + " days";
        return d.toHours() == 1 ? "1 hour" : d.toHours() + " hours";
    }

    static Label text(String t, String style) {
        var l = new Label(t);
        l.getStyleClass().add(style);
        return l;
    }

    static Node opt(String key, Node body, boolean selected, Runnable click) {
        var box = new HBox(10, text(key, "key"), body);
        box.getStyleClass().add("opt");
        if (selected) box.getStyleClass().add("sel");
        box.setAlignment(Pos.CENTER_LEFT);
        box.setOnMouseClicked(e -> click.run());
        return box;
    }
}
