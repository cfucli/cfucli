package cfucli.cli;

import module java.base;
import cfucli.node.NodeClient;
import cfucli.relay.SettingsStore;

/** Where this cli is running from, so it can start a node with the same code.
 *  <p>
 *  Two shapes. On the JVM this cli sits in the jar that also holds the node and the window, so it
 *  starts them from that jar. As a native image (cfucli-native.exe, built by the {@code native}
 *  profile) it holds only the cli: the node and the window stay on the JVM, and are started by
 *  asking the JVM cfucli beside it - {@code cfucli.exe} (jr) or {@code cfucli.jar} in the same
 *  folder, or the jar named by {@code appJar} in the settings - to run {@code node start}. */
public final class Self {

    public static boolean isNative() {
        return System.getProperty("org.graalvm.nativeimage.imagecode") != null;
    }

    /** The jar this cli runs from. Not defined for the native image: use {@link #jvm()} there. */
    public static Path jar() {
        if (isNative()) return jvm().orElseThrow(Self::noJvm);
        try {
            var src = Self.class.getProtectionDomain().getCodeSource();
            if (src == null) throw new IllegalStateException("cannot locate the cfucli jar");
            return Paths.get(src.getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException("cannot locate the cfucli jar", e);
        }
    }

    /** The native exe itself. */
    static Optional<Path> exe() {
        return ProcessHandle.current().info().command().map(Paths::get);
    }

    /** The JVM cfucli a native cli delegates the node and the window to. */
    public static Optional<Path> jvm() {
        var here = exe().map(Path::toAbsolutePath).orElse(null);
        if (here != null && here.getParent() != null) {
            for (var name : List.of("cfucli.exe", "cfucli", "cfucli.jar")) {
                var p = here.getParent().resolve(name);
                if (Files.isRegularFile(p) && !p.equals(here)) return Optional.of(p);
            }
        }
        var configured = SettingsStore.load().appJar();
        if (configured != null && !configured.isBlank() && Files.isRegularFile(Paths.get(configured.trim())) && besideRunning(Paths.get(configured.trim())))
            return Optional.of(Paths.get(configured.trim()));
        return Optional.empty();
    }

    /** {@code appJar} in the settings is a file any program of this user can write, and the code it names holds the vault:
     *  it counts only when it sits in the folder of the cfucli that is running (review M4). */
    public static boolean besideRunning(Path candidate) {
        try {
            var here = (isNative() ? exe().orElse(null) : jar());
            var a = candidate.toAbsolutePath().normalize().getParent();
            var b = here == null ? null : here.toAbsolutePath().normalize().getParent();
            return a != null && a.equals(b);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static IllegalStateException noJvm() {
        return new IllegalStateException("this native cfucli needs the JVM cfucli beside it to run the node and the window:"
                + " put cfucli.exe or cfucli.jar next to " + exe().map(Path::toString).orElse("it")
                + ", or set appJar in " + SettingsStore.path());
    }

    /** A command line that runs the JVM cfucli at {@code p} with {@code args}. */
    static List<String> jvmCommand(Path p, String... args) {
        var cmd = new ArrayList<String>();
        if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            cmd.add(cfucli.relay.SelfJvm.java(null, false).toString());
            cmd.addAll(cfucli.relay.SelfJvm.FLAGS);
            cmd.addAll(List.of("-jar", p.toString()));
        } else {
            cmd.add(p.toString());
        }
        cmd.addAll(List.of(args));
        return cmd;
    }

    public static NodeClient ensureNode(NodeClient c) {
        return ensureNode(c, false);
    }

    /** Makes sure the home's node runs. {@code default} on a desktop is the app (tray, window hidden, no focus); anything
     *  else, or a machine with no desktop, or {@code headless}, is the headless node. An app that cannot start here (its
     *  toolkit failed) falls back once to the headless node, and says so. */
    public static NodeClient ensureNode(NodeClient c, boolean headless) {
        if (c.running()) return c;
        var app = "default".equals(c.node()) && Desktop.available(Desktop.Facts.real(), headless, SettingsStore.load().app());
        if (!app) return headlessNode(c);
        try {
            return Launch.startApp(c);
        } catch (Launch.AppDidNotStart e) {
            Out.err("cfucli: the app could not start here (" + e.getMessage() + "); starting a headless node instead.");
            return headlessNode(c);
        }
    }

    /** Starts the headless node if it is not running, from this jar or, native, through the JVM cfucli. */
    static NodeClient headlessNode(NodeClient c) {
        if (c.running()) return c;
        if (!isNative()) return c.ensureRunning(null, jar());
        var cmd = jvmCommand(jvm().orElseThrow(Self::noJvm), "node", "start", "--node", c.node(), "--headless");
        try {
            var p = inheritHome(new ProcessBuilder(cmd)).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            p.waitFor(Launch.UP.toSeconds(), TimeUnit.SECONDS);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start " + cmd.getFirst(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Launch.awaitNode(c.node(), Duration.ofSeconds(5));
    }

    /** The JVM this starts must use the same home as this process. A native image takes
     *  {@code -Duser.home=} on its own command line, which a child does not inherit; without this a
     *  native cli run against a scratch home starts its node in the real one. JAVA_TOOL_OPTIONS
     *  reaches the JVM whether jr or java starts it. */
    static ProcessBuilder inheritHome(ProcessBuilder pb) {
        cfucli.relay.SelfJvm.scrub(pb);
        if (!isNative()) return pb;
        var home = System.getProperty("user.home");
        if (home == null) return pb;
        var opt = "-Duser.home=" + (home.contains(" ") ? "\"" + home + "\"" : home);
        var prev = pb.environment().get("JAVA_TOOL_OPTIONS");
        pb.environment().put("JAVA_TOOL_OPTIONS", prev == null || prev.isBlank() ? opt : prev + " " + opt);
        return pb;
    }

    private Self() {}
}
