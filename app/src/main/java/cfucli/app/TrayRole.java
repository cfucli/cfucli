package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.scene.control.SeparatorMenuItem;
import littlejlib.fxtray.FxTray;

import static littlejlib.fxtray.FxTray.item;

/** One tray icon for the machine, however many nodes are running.
 *  <p>
 *  A separate role of the same exe, holding no state at all: it finds nodes by reading the port
 *  files they already write and talks to each over the loopback protocol the cli already uses. So
 *  it can be killed and restarted mid-session without touching anything live, and nodes work
 *  perfectly well with no tray running - which is what keeps the headless and agent paths honest.
 *  <p>
 *  The alternatives are worse in specific ways. A tray icon per node gives Windows N icons to hide
 *  in the overflow. Folding the tray into the first node makes one node special and raises the
 *  question of what happens when that one exits.
 *  <p>
 *  The menu is short: the keyboard surface is the main window, which is also why a click on the
 *  icon opens that rather than the menu. Its Exit is the window's Exit (ExitCfucli). */
public final class TrayRole {

    /** Set once a tray has started in this process; it lives until Exit ends the process, so a
     *  closing launcher must not end it (see Idle). */
    static volatile boolean started;
    static final Duration LOOK = Duration.ofSeconds(15);

    MainWindow manager;
    FxTray tray;
    volatile String line = "";
    final AtomicBoolean looking = new AtomicBoolean();

    public void start() {
        start(false);
    }

    /** {@code background}: the tray icon only, the window stays hidden and no focus is taken (a cli started the app). */
    public void start(boolean background) {
        started = true;
        Platform.setImplicitExit(false);
        manager = new MainWindow();
        manager.exit = this::quit;
        var haveTray = install();
        if (!haveTray) {
            // No tray on this desktop, so the window IS the app: its close is Exit, and Esc only minimises it.
            manager.hide = () -> manager.stage.setIconified(true);
            manager.stage.setOnCloseRequest(e -> {
                e.consume();
                ExitCfucli.from(manager);
            });
        }
        // with no tray there is nowhere to find a hidden window: it iconifies instead of hiding (TrayRole, decision 2)
        if (!background) manager.show();
        else if (!haveTray) {
            manager.stage.setIconified(true);
            manager.stage.show();
        }
    }

    boolean install() {
        tray = FxTray.of("cfucli")
                .icon(Icons.tray())
                .color("#B72A22")
                .tooltip(() -> line.isEmpty() ? "cfucli" : "cfucli: " + line)
                .status(() -> {
                    look();
                    return line;
                })
                .items(() -> List.of(
                        item("Open cfucli", manager::show),
                        new SeparatorMenuItem(),
                        item("Share this machine...", () -> spawn("--host")),
                        item("Connect to a machine...", this::spawn),
                        new SeparatorMenuItem(),
                        item("Exit cfucli", () -> ExitCfucli.from(manager))))
                .onClick(manager::show);
        if (!tray.install()) return false;
        // A daemon timer, not a Timeline: a running animation keeps JavaFX pulsing 60 times a second, window hidden or not.
        Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("tray-look").daemon().factory())
                .scheduleWithFixedDelay(() -> Platform.runLater(this::look), 0, LOOK.toSeconds(), TimeUnit.SECONDS);
        return true;
    }

    /** The status line, from the window's own snapshot while it shows (fresh every few seconds),
     *  otherwise read from the nodes in the background. */
    void look() {
        if (manager.stage.isShowing()) {
            show(TrayStatus.line(manager.snap));
            return;
        }
        if (!looking.compareAndSet(false, true)) return;
        Thread.ofPlatform().name("tray-status").daemon().start(() -> {
            try {
                var now = TrayStatus.read();
                Platform.runLater(() -> show(now));
            } finally {
                looking.set(false);
            }
        });
    }

    void show(String now) {
        if (now.equals(line)) return;
        line = now;
        tray.refresh();
    }

    void spawn(String... role) {
        try {
            var args = new ArrayList<>(List.of(role));
            args.addAll(List.of("--node", NodeHost.freeName(AppArgs.DEFAULT_NODE)));
            Relaunch.spawn(manager == null ? null : manager.handoverFrom(), args.toArray(String[]::new));
        } catch (RuntimeException e) {
            tray.balloon("cfucli", Dialogs.reason(e), false, manager::show);
        }
    }

    /** The end, once Exit has decided: the icon goes first, then the process. */
    void quit() {
        if (tray != null) tray.remove();
        Shutdown.now(null, null);
    }
}
