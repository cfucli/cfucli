package cfucli.cli;

import module java.base;
import cfucli.node.NodeClient;
import cfucli.node.NodeInfo;
import cfucli.relay.Home;
import cfucli.relay.SelfJvm;

/** Starting the other halves of this tool from the cli: the window, or a headless node when there
 *  is no window to be had. Both write their output to a log under the run directory, because a
 *  process started in the background that fails silently is the thing this project has lost the
 *  most time to. */
public final class Launch {

    public static final Duration UP = Duration.ofSeconds(45), SESSION = Duration.ofSeconds(40);

    public static Path log(String node) {
        return Home.subdir("run").resolve("node-" + node + ".log");
    }

    /** An exe is this cfucli.exe (jr starts the JVM with its own flags, the window verb the window); a jar runs on
     *  javaw with the same flags (SelfJvm). */
    public static void app(Path jar, String node, List<String> extra) {
        var args = new ArrayList<String>(List.of("--host", "--node", node));
        args.addAll(extra);
        var cmd = AppJar.isExe(jar)
                ? SelfJvm.viaExe(jar, Stream.concat(Stream.of("window"), args.stream()).toList())
                : SelfJvm.viaJava(null, true, dock(), jar, AppJar.MAIN, args);
        spawn(cmd, node);
    }

    /** The app was started and ended without the node's port file appearing. */
    public static final class AppDidNotStart extends RuntimeException {
        public AppDidNotStart(String why) {
            super(why);
        }
    }

    /** The command that starts the app for a cli: the tray, the window hidden, focus never taken. Through the jr exe this
     *  cli runs from, so the process is cfucli.exe with its baked flags. */
    static List<String> appCommand() {
        var verbs = List.of("window", "--tray", "--background");
        if (Self.isNative()) return Self.jvmCommand(Self.jvm().orElseThrow(Self::noJvm), verbs.toArray(String[]::new));
        var exe = SelfJvm.exe();
        return exe.isPresent() ? SelfJvm.viaExe(exe.get(), verbs)
                : SelfJvm.viaJava(null, true, dock(), Self.jar(), AppJar.MAIN, verbs.subList(1, verbs.size()));
    }


    /** Starts the app and waits for its port file. A second app of the same home exits quietly (the first holds the
     *  window lock), so an early exit is not a failure while the other one comes up; only a nonzero exit with no node
     *  means the app could not start. */
    public static NodeClient startApp(NodeClient c) {
        Process p;
        try {
            p = Self.inheritHome(new ProcessBuilder(appCommand())).redirectErrorStream(true).redirectOutput(log(c.node()).toFile()).start();
        } catch (IOException e) {
            throw new AppDidNotStart(e.getMessage());
        }
        return awaitApp(p, c, EXIT_GRACE, NodeClient.START_TIMEOUT);
    }

    /** How long a process that ended (even with exit 0) is given for the node it left to another app to appear. */
    static final Duration EXIT_GRACE = Duration.ofSeconds(10);

    /** An app that exits quietly because another one holds the window lock is waited for only {@code grace}: when no node
     *  is up by then, the lock is held by something that is not a cfucli app (review L1), and the caller falls back to
     *  the headless node instead of waiting out {@code limit}. */
    static NodeClient awaitApp(Process p, NodeClient c, Duration grace, Duration limit) {
        var deadline = Instant.now().plus(limit);
        Instant exited = null;
        while (Instant.now().isBefore(deadline)) {
            if (c.running()) return c;
            if (!p.isAlive()) {
                if (exited == null) exited = Instant.now();
                if (p.exitValue() != 0)
                    throw new AppDidNotStart("it exited with " + p.exitValue() + ", see " + log(c.node()));
                if (Instant.now().isAfter(exited.plus(grace)))
                    throw new AppDidNotStart("it exited at once and no node came up: another program holds run/window.lock or run/home.lock of this home");
            }
            sleep(200);
        }
        throw new IllegalStateException("started the app but its node never opened its endpoint - see " + log(c.node()));
    }

    public static void headless(String node) {
        Self.ensureNode(new NodeClient(node), true);
    }

    static void spawn(List<String> cmd, String node) {
        try {
            Self.inheritHome(new ProcessBuilder(cmd)).redirectErrorStream(true).redirectOutput(log(node).toFile()).start();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start " + cmd.getFirst(), e);
        }
    }

    /** On macOS the Dock shows a JVM as "java" with a coffee cup unless told otherwise, and only
     *  the launch command can tell it - by the time JavaFX starts, the Dock entry exists. The icon
     *  is the one the installer builds from the logo; a machine without it still gets the name. */
    static List<String> dock() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) return List.of();
        var icns = cfucli.relay.Home.file("cfucli.icns");
        return Files.isRegularFile(icns) ? List.of("-Xdock:name=cfucli", "-Xdock:icon=" + icns)
                                         : List.of("-Xdock:name=cfucli");
    }

    public static NodeClient awaitNode(String node, Duration timeout) {
        var c = new NodeClient(node);
        var deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (c.running()) return c;
            sleep(200);
        }
        throw new IllegalStateException("node '" + node + "' never opened its port - see " + log(node));
    }

    /** The window claims the node before it has a session, so being up is not being ready. */
    public static void awaitHostSession(NodeClient c, Duration timeout) {
        var deadline = Instant.now().plus(timeout);
        var last = "";
        while (Instant.now().isBefore(deadline)) {
            try {
                var r = c.call("status", Map.of(), Duration.ofSeconds(10));
                if (r.hasNonNull("host")) return;
            } catch (RuntimeException e) {
                last = " (" + e.getMessage() + ")";
            }
            sleep(250);
        }
        throw new IllegalStateException("node '" + c.node() + "' started but never opened a shell" + last
                                        + " - see " + log(c.node()));
    }

    public static boolean nodeRunning(String node) {
        return NodeInfo.read(node).filter(NodeInfo::processAlive).isPresent();
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Launch() {}
}
