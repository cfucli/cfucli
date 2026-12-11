package cfucli.relay;

import module java.base;

/** How cfucli starts another JVM of its own (a node, a window). Through the jr exe that started this process, so
 *  the new one runs with the launcher's own vmArgs and shows as cfucli in the task manager (user, 2026-12-09); with
 *  java only when no jr exe started this one (a run from a jar, the tests), and then with the same flags. */
public final class SelfJvm {

    static final String JR = "io.github.jarrunner.jr.", CLI = "cfucli.cli.CfuCli";

    /** bundle/pom.xml's vmArgs, for a JVM started without jr; SelfJvmTest keeps the two equal. Serial, a 512 MB cap
     *  and a heap that gives back what it does not use (PRP 0016, 00160C-node-memory.md); no attach API and no
     *  hsperfdata (audit H3). */
    public static final List<String> FLAGS = List.of(
            "--enable-native-access=ALL-UNNAMED", "-Dsun.net.useExclusiveBind=false", "-Xlog:aot*=off",
            "-XX:+DisplayVMOutputToStderr", "-XX:+DisableAttachMechanism", "-XX:+PerfDisableSharedMem",
            "-XX:+UseSerialGC", "-Xms16m", "-Xmx512m", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30", "-XX:-ShrinkHeapInSteps");

    /** What decides which code a JVM runs besides its command line: a program that only controls the environment of a
     *  cfucli it asks to start the app or a node must not choose that code (review M4). Removed from the child; the
     *  home of a native image goes in afterwards, by the one place that sets it (cli Self.inheritHome). */
    public static ProcessBuilder scrub(ProcessBuilder pb) {
        for (var k : List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS")) pb.environment().remove(k);
        return pb;
    }

    /** The jr exe that started this process, when it carries the cli (every cfucli.exe since 0.4) and can be given
     *  this home (see {@link #viaExe}). */
    public static Optional<Path> exe() {
        var self = System.getProperty(JR + "exe");
        if (self == null || self.isBlank() || !homeFits()) return Optional.empty();
        try {
            Class.forName(CLI, false, SelfJvm.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return Optional.empty();
        }
        var p = Paths.get(self);
        return Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    /** The vmArgs jr baked into the exe that started this process; FLAGS when jr did not start it. */
    public static List<String> flags() {
        var baked = new ArrayList<String>();
        for (String v; (v = System.getProperty(JR + "jvm.vmArgs." + baked.size())) != null; ) baked.add(v);
        return baked.isEmpty() ? FLAGS : List.copyOf(baked);
    }

    /** This cfucli again: {@code exe <verb line>} when jr started this process, else {@code java <flags> -cp jar main
     *  <args>}. */
    public static List<String> command(Path javaHome, Path jar, String main, List<String> exeArgs, List<String> javaArgs) {
        return exe().map(e -> viaExe(e, exeArgs)).orElseGet(() -> viaJava(javaHome, false, List.of(), jar, main, javaArgs));
    }

    /** The exe runs with its own vmArgs. jr options go first: no AOT cache while this run is still creating it (a
     *  second process would write the same file; jr has no lock for that), and a home that is not this user's own
     *  goes along (a test copy must stay in its scratch home), which replaces the exe's vmArgs, so they are repeated.
     *  Such a home with a space in it cannot ride inside {@code -Xjr:vm.args} (Java does not escape the quotes it would
     *  need), so {@link #exe} declines and the caller starts java instead. */
    public static List<String> viaExe(Path exe, List<String> args) {
        var cmd = new ArrayList<String>(List.of(exe.toString()));
        var home = System.getProperty("user.home");
        var foreign = !ownHome(home);
        if (foreign || "creating".equals(System.getenv("JR_AOT_STATE"))) cmd.add("-Xjr:aot=false");
        if (foreign && homeFits()) {
            var vm = new ArrayList<>(flags());
            vm.add("-Duser.home=" + home);
            cmd.add("-Xjr:vm.args=" + String.join(" ", vm));
        }
        cmd.addAll(args);
        return cmd;
    }

    static boolean homeFits() {
        var home = System.getProperty("user.home");
        return ownHome(home) || home.chars().noneMatch(Character::isWhitespace) && flags().stream().noneMatch(f -> f.contains(" "));
    }

    /** java(w) from {@code javaHome} (this JVM's when null) with FLAGS, this home, {@code extra} and the class path. */
    public static List<String> viaJava(Path javaHome, boolean windowless, List<String> extra, Path jar, String main, List<String> args) {
        var cmd = new ArrayList<String>(List.of(java(javaHome, windowless).toString()));
        cmd.addAll(FLAGS);
        cmd.add("-Duser.home=" + System.getProperty("user.home"));
        cmd.addAll(extra);
        cmd.addAll(List.of("-cp", jar.toString(), main));
        cmd.addAll(args);
        return cmd;
    }

    /** javaw where there is one and a console is not wanted, java otherwise. */
    public static Path java(Path javaHome, boolean windowless) {
        var home = javaHome != null ? javaHome.toString() : System.getProperty("java.home");
        if (home == null) return Paths.get(Platform.javaExecutable(windowless));
        var bin = Paths.get(home).resolve("bin");
        var w = bin.resolve(Platform.javaExecutable(true));
        return windowless && Files.isRegularFile(w) ? w : bin.resolve(Platform.javaExecutable(false));
    }

    /** The home the operating system gives this user, which a JVM started without -Duser.home gets anyway. */
    static boolean ownHome(String home) {
        var os = System.getenv(Platform.isWindows() ? "USERPROFILE" : "HOME");
        if (home == null || os == null || os.isBlank()) return home == null;
        var a = Paths.get(home).toAbsolutePath().normalize().toString();
        var b = Paths.get(os).toAbsolutePath().normalize().toString();
        return Platform.isWindows() ? a.equalsIgnoreCase(b) : a.equals(b);
    }

    private SelfJvm() {}
}
