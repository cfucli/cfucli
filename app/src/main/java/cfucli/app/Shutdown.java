package cfucli.app;

import javafx.application.Platform;

/** Closing the window is how a person stops this, so it has to actually stop.
 *  <p>
 *  The order matters. The session ends first, which tells the relay and locks the remote out for
 *  good; then the node's socket goes, which removes the port file the tray and the cli discover it
 *  by; then the toolkit. Leaving the port file behind is what makes a later run refuse to start
 *  with a name it should have been able to use. */
public final class Shutdown {

    /** Runs first on every exit: the main window ends a session it holds itself, so its node leaves no port file. */
    public static volatile Runnable beforeExit = () -> {};

    public static void now(NodeHost host, TerminalView view) {
        try {
            beforeExit.run();
        } catch (RuntimeException ignored) {
        }
        try {
            if (view != null) view.close();
        } catch (RuntimeException ignored) {
        }
        try {
            if (host != null) host.close();
        } catch (RuntimeException ignored) {
        }
        try {
            AppNode.close();
        } catch (RuntimeException ignored) {
        }
        Platform.exit();
        // The relay keeps non-daemon threads alive in some states (pty4j did too), and a window a
        // person closed must not leave a process behind in the task manager.
        new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
            }
            System.exit(0);
        }, "exit-guard").start();
    }

    private Shutdown() {}
}
