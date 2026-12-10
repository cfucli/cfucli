package cfucli.app;

import module java.base;
import javafx.application.Platform;

/** cfucli's one Exit: the rail's button, the tray menu's row, and the window's close when the
 *  desktop has no tray all come here. Sessions and background nodes are processes of their own, so
 *  leaving them running or stopping them is the person's choice, asked whenever there is anything
 *  to lose. A session held in the window itself ends with it either way. Every approval ends with Exit, in
 *  every node (audit M8); a crash or a restart keeps them. */
final class ExitCfucli {

    static final int CANCEL = 0, KEEP = 1, STOP = 2;
    static final List<String>
            ASK = List.of("Cancel", "Exit, keep them running", "Exit and stop everything"),
            ASK_OWN = List.of("Cancel", "Exit and end it");

    static final AtomicBoolean ASKING = new AtomicBoolean();

    /** The nodes are read afresh first: a window that was hidden holds an old picture of them. */
    static void from(MainWindow w) {
        if (!ASKING.compareAndSet(false, true)) return;
        Thread.ofPlatform().name("window-exit").daemon().start(() -> {
            var now = nodes(w);
            Platform.runLater(() -> {
                try {
                    decide(w, now);
                } finally {
                    ASKING.set(false);
                }
            });
        });
    }

    static List<NodeCard> nodes(MainWindow w) {
        try {
            return w.nodesNow.get();
        } catch (RuntimeException e) {
            return w.snap.nodes();
        }
    }

    static void decide(MainWindow w, List<NodeCard> nodes) {
        var own = w.ownHost == null ? null : w.ownHost.node();
        var others = nodes.stream().filter(n -> !n.node().equals(own)).toList();
        if (others.isEmpty() && own == null) {
            endLeases(w);
            w.exit.run();
            return;
        }
        var sessions = (int) nodes.stream().filter(n -> "host".equals(n.role()) || "viewer".equals(n.role())).count();
        var options = others.isEmpty() ? ASK_OWN : ASK;
        var choice = w.askExit.applyAsInt(question(sessions, own != null, others.isEmpty()), options);
        if (choice == STOP && !others.isEmpty()) stopThenExit(w, others);
        else if (choice > CANCEL) {
            endLeases(w);
            w.exit.run();
        }
    }

    static void endLeases(MainWindow w) {
        try {
            w.endLeases.run();
        } catch (RuntimeException e) {
            System.err.println("[cfucli-app] ending the approvals: " + Dialogs.reason(e));
        }
    }

    static String question(int sessions, boolean own, boolean onlyOwn) {
        if (onlyOwn) return "The session in this window ends when cfucli exits.";
        var running = switch (sessions) {
            case 0 -> "No session is open, but cfucli is still running in the background.";
            case 1 -> "1 session is open.";
            default -> sessions + " sessions are open.";
        };
        return running + (own ? " The one in this window ends either way." : "")
                + " Stopping everything ends every session and closes its window.";
    }

    /** Over the window, shown first when Exit came from the tray. */
    static int ask(MainWindow w, String question, List<String> options) {
        if (!w.stage.isShowing()) w.show();
        var choice = Dialogs.choose(w.stage, "Exit cfucli?", question, options, Icons.TRAY_ACCENT, true);
        return choice == STOP && !Physical.confirmed("stop everything", "Every session ends and its window closes.") ? CANCEL : choice;
    }

    static void stopThenExit(MainWindow w, List<NodeCard> nodes) {
        // or the next refresh finds no node and starts one again
        w.ticker.stop();
        MainWindow.STARTED_NODE.set(true);
        w.message.setText("stopping...");
        Thread.ofPlatform().name("window-exit").start(() -> {
            nodes.forEach(n -> stop(w, n));
            endLeases(w);
            Platform.runLater(w.exit);
        });
    }

    /** Asked first; a node that refuses or does not answer is ended, as an update already does. */
    static void stop(MainWindow w, NodeCard n) {
        try {
            w.nodeCall.apply(n.node(), "shutdown");
        } catch (RuntimeException e) {
            System.err.println("[cfucli-app] stopping node " + n.node() + ": " + Dialogs.reason(e));
            if (n.pid() != null) ProcessHandle.of(n.pid()).ifPresent(ProcessHandle::destroy);
        }
    }

    private ExitCfucli() {}
}
