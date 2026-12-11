package cfucli.app;

import module java.base;
import javafx.application.Platform;
import cfucli.node.NodeInfo;

/** The home's node, held by the app itself: taken at start on a thread of its own (before anything is shown), kept
 *  until Exit. Everything a background node did (vault, store, relay, presence, the pipe door the cli uses) happens in
 *  this process. When another process already holds {@code default} (an older cfucli, or a headless node of this
 *  version), the person is asked once; never silently. */
final class AppNode {

    static final String NAME = AppArgs.DEFAULT_NODE;

    static volatile NodeHost host;
    static volatile String problem;
    static final CountDownLatch SETTLED = new CountDownLatch(1);

    /** The app's node, or null when it has none (not yet, or another process kept the name). */
    static NodeHost host() {
        return host;
    }

    static boolean isMain(String node) {
        var h = host;
        return h != null && h.node().equals(node);
    }

    /** Starts taking the node on a daemon thread; the window asks {@link #await} before it reads. */
    static void begin(Runnable whenUp) {
        Thread.ofPlatform().name("app-node").daemon().start(() -> {
            try {
                host = take();
                if (host != null) whenUp.run();
            } catch (RuntimeException e) {
                problem = Dialogs.reason(e);
                System.err.println("[cfucli-app] the node did not start: " + problem);
            } finally {
                SETTLED.countDown();
            }
        });
    }

    static boolean await(Duration limit) {
        try {
            return SETTLED.await(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Tries the name; when another process holds it, asks whether to stop it and take over. */
    static NodeHost take() {
        try {
            return NodeHost.open(NAME, NodeInfo.APP);
        } catch (NodeBusy busy) {
            if (!askTakeOver(busy.held)) {
                problem = busy.getMessage() + ", and it was left running: the window uses that node";
                return null;
            }
            NodeHost.evict(busy.held, Duration.ofSeconds(20));
            return NodeHost.open(NAME, NodeInfo.APP);
        } catch (cfucli.node.HomeLock.Held held) {
            problem = held.getMessage();
            return null;
        }
    }

    /** One question, over whatever is on screen; ends sessions of the other node, so only on yes. */
    static boolean askTakeOver(NodeInfo held) {
        var what = held.isApp() ? "another cfucli app" : held.kind() == null ? "a node from an older cfucli" : "a background node";
        var answer = new CompletableFuture<Integer>();
        Platform.runLater(() -> answer.complete(Dialogs.choose(null, "A cfucli node is already running",
                "Your machine already runs " + what + " (pid " + held.pid() + ") that holds this home's node. Stop it and take over? "
                + "Any session it serves ends. Without it, this window works through that node.",
                List.of("Leave it running", "Stop it and take over"), Icons.TRAY_ACCENT)));
        try {
            return answer.get() == 1;
        } catch (InterruptedException | ExecutionException e) {
            return false;
        }
    }

    /** A passphrase typed in this app was accepted by the app's own node: the app is let in (trusted over the pipe and
     *  by InProcessNode) from now until something ends it. Not for the node of a session window. */
    static void proved(cfucli.node.NodeService service) {
        if (isMain(service.nodeName())) service.trustOwnProcess();
    }

    /** Ends the node with the app: sessions, pipe door, store. */
    static void close() {
        var h = host;
        host = null;
        if (h != null) h.close();
    }

    private AppNode() {}
}
