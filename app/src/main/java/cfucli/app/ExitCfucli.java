package cfucli.app;

import module java.base;
import javafx.application.Platform;
import cfucli.node.NodeInfo;

/** cfucli's one Exit: the rail's button, the tray menu's row, and the window's close when the desktop has no tray all
 *  come here, and it has one meaning: everything ends. The node lives in this process, so its sessions end with it;
 *  a window process still started from here (a share or connect window of this version) is stopped too. When there is
 *  anything to lose (an open session, an approval an agent holds) one question lists it, and the physical-input rule
 *  stays for the confirmation. Every approval ends with Exit, in every node (audit M8); a crash or a restart keeps them. */
final class ExitCfucli {

    static final int CANCEL = 0, EXIT = 1;
    static final List<String> ASK = List.of("Cancel", "Exit and end everything");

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
        var others = nodes.stream().filter(n -> !AppNode.isMain(n.node())).toList();
        var sessions = (int) nodes.stream().filter(n -> "host".equals(n.role()) || "viewer".equals(n.role())).count();
        var approvals = w.snap.leases() == null ? 0 : w.snap.leases().path("leases").size();
        if (sessions == 0 && approvals == 0) {
            finish(w, others);
            return;
        }
        if (w.askExit.applyAsInt(question(sessions, approvals), ASK) > CANCEL) finish(w, others);
    }

    static void finish(MainWindow w, List<NodeCard> others) {
        if (others.isEmpty()) {
            endLeases(w);
            w.exit.run();
            return;
        }
        w.ticker.stop();
        w.message.setText("stopping...");
        Thread.ofPlatform().name("window-exit").start(() -> {
            others.forEach(n -> stop(w, n));
            endLeases(w);
            Platform.runLater(w.exit);
        });
    }

    static void endLeases(MainWindow w) {
        try {
            w.endLeases.run();
        } catch (RuntimeException e) {
            System.err.println("[cfucli-app] ending the approvals: " + Dialogs.reason(e));
        }
    }

    static String question(int sessions, int approvals) {
        var parts = new ArrayList<String>();
        if (sessions > 0) parts.add(sessions == 1 ? "1 session is open" : sessions + " sessions are open");
        if (approvals > 0) parts.add(approvals == 1 ? "1 approval an agent holds ends" : approvals + " approvals agents hold end");
        return String.join(", and ", parts) + ". Exiting ends them all and closes every window.";
    }

    /** Over the window, shown first when Exit came from the tray. */
    static int ask(MainWindow w, String question, List<String> options) {
        if (!w.stage.isShowing()) w.show();
        var choice = Dialogs.choose(w.stage, "Exit cfucli?", question, options, Icons.TRAY_ACCENT, true);
        return choice == EXIT && !Physical.confirmed("exit cfucli", "Every session ends and its window closes.") ? CANCEL : choice;
    }

    /** Asked first; a node that refuses or does not answer is ended, as an update already does. */
    static void stop(MainWindow w, NodeCard n) {
        try {
            w.nodeCall.apply(n.node(), "shutdown");
        } catch (RuntimeException e) {
            System.err.println("[cfucli-app] stopping node " + n.node() + ": " + Dialogs.reason(e));
            // only the process the node file was written by, and only a cfucli program (review L2)
            if (n.pid() != null) NodeInfo.read(n.node()).filter(i -> i.pid() == n.pid() && i.endable())
                    .ifPresent(i -> ProcessHandle.of(i.pid()).ifPresent(ProcessHandle::destroy));
        }
    }

    private ExitCfucli() {}
}
