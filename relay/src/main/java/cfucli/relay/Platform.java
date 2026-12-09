package cfucli.relay;

import java.util.List;

/** The handful of things that differ by OS: which shell a new session opens, and what the java
 *  launcher next to this jar is called. Everything else in this project - pty4j, the relay, the
 *  recorder - is already cross-platform; this is where the Windows-only assumptions used to hide. */
public final class Platform {

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** cmd.exe on Windows; the user's own shell (falling back to a sane default) elsewhere. */
    public static String defaultShell() {
        if (isWindows()) return "cmd.exe";
        var sh = System.getenv("SHELL");
        return sh == null || sh.isBlank() ? "/bin/zsh" : sh;
    }

    /** The java launcher next to whatever JVM is running this: java(w).exe on Windows, java
     *  everywhere else - pty4j and ProcessBuilder both take a bare name and resolve it fine. */
    public static String javaExecutable(boolean windowless) {
        return isWindows() ? (windowless ? "javaw.exe" : "java.exe") : "java";
    }

    /** On every JVM cfucli starts (audit H3): no attach API, so {@code jcmd <pid> GC.heap_dump} or a loaded agent
     *  cannot read the open vault out of a node or window, and no hsperfdata file advertising the process. The jr
     *  launcher's own list is in bundle/pom.xml (vmArgs) and pkg/*.jrc. */
    public static final List<String> JVM_HARDENING = List.of("-XX:+DisableAttachMechanism", "-XX:+PerfDisableSharedMem");

    private Platform() {}
}
