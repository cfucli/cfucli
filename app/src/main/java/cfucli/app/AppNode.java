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
            return NodeHost.open(NAME, NodeInfo.APP, AppNode::beforeDoor);
        } catch (NodeBusy busy) {
            if (!askTakeOver(busy.held)) {
                ForeignNodeGuard.ACCEPTED.add(busy.held.pid());
                problem = busy.getMessage() + ", and it was left running: the window uses that node";
                return null;
            }
            NodeHost.evict(busy.held, Duration.ofSeconds(20));
            return NodeHost.open(NAME, NodeInfo.APP, AppNode::beforeDoor);
        } catch (cfucli.node.HomeLock.Held held) {
            problem = held.getMessage();
            // A program holds the lock and may have left a node file of its own (review N3): unless it runs from this install,
            // the person is told what it is and decides by hand; without a yes the window never sends it the passphrase.
            NodeInfo.read(NAME).filter(NodeInfo::processAlive).filter(i -> !ForeignNodeGuard.recognised(i)).ifPresent(i -> {
                if (askUseHolder(i)) ForeignNodeGuard.ACCEPTED.add(i.pid());
            });
            return null;
        }
    }

    static boolean askUseHolder(NodeInfo held) {
        var answer = new CompletableFuture<Integer>();
        Platform.runLater(() -> answer.complete(Dialogs.choose(null, "Another program holds this home's node",
                "This program holds the node of this home, and it is not part of this cfucli:\n" + describe(held)
                + "\n\nUse it? The window would send it your passphrase when you unlock. Say no unless you started it yourself.",
                List.of("No, do not use it", "Yes, I started it"), Icons.TRAY_ACCENT, true)));
        try {
            return answer.get() == 1;
        } catch (InterruptedException | ExecutionException e) {
            return false;
        }
    }

    /** One question, over whatever is on screen; ends sessions of the other node, so only on yes. */
    static boolean askTakeOver(NodeInfo held) {
        var answer = new CompletableFuture<Integer>();
        // by hand only: a program that clicks must not end another node, nor send the passphrase to whatever answers there (review M3)
        Platform.runLater(() -> answer.complete(Dialogs.choose(null, "A cfucli node is already running",
                "A node from an older cfucli holds this home's node:\n" + describe(held) + "\n\nStop it and take over? "
                + "Any session it serves ends. If you leave it running and do not recognise this program, do not type your passphrase here.",
                List.of("Leave it running", "Stop it and take over"), Icons.TRAY_ACCENT, true)));
        try {
            return answer.get() == 1;
        } catch (InterruptedException | ExecutionException e) {
            return false;
        }
    }

    /** A passphrase typed in this app was accepted by the app's own node: the app is let in (trusted over the pipe and
     *  by the window's direct line) from now until something ends it. Not for the node of a session window. */
    static void proved(cfucli.node.NodeService service) {
        if (isMain(service.nodeName())) service.trustOwnProcess();
    }

    /** The main window, once the tray has built it (CfuCliApp.wire); the consent prompt shows over it when it shows. */
    static volatile MainWindow window;

    static javafx.stage.Stage ownerStage() {
        var w = window;
        return w != null && w.stage.isShowing() ? w.stage : null;
    }

    /** Before the endpoint opens: no moment where the one-time password alone is the consent, and an agent's call finds
     *  the approval window (review L3). Built on the FX thread, which the toolkit's own objects need. */
    static void beforeDoor(cfucli.node.NodeService service) {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try {
                service.gate().localApprover(FxApprover.inProcess(service));
                service.consent(new FxConsentGate(AppNode::ownerStage));
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        try {
            done.get(30, TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the approval window could not be set up: " + e.getMessage(), e);
        }
    }

    /** What the person needs to recognise the holder: its program, when it started, its pid. */
    static String describe(NodeInfo held) {
        var h = ProcessHandle.of(held.pid());
        var image = h.flatMap(p -> p.info().command()).orElse("(unknown program)");
        var start = h.flatMap(p -> p.info().startInstant()).map(Object::toString).orElse("unknown time");
        return image + "\nstarted " + start + ", pid " + held.pid();
    }

    /** Ends the node with the app: sessions, pipe door, store. */
    static void close() {
        var h = host;
        host = null;
        if (h != null) h.close();
    }

    private AppNode() {}
}
