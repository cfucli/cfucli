package cfucli.cli;

import module java.base;

/** Whether this process runs where a person can see a window, which decides whether a cli that finds no node starts
 *  the app (tray, window hidden) or a headless node. One place decides it. Overrides: CFUCLI_HEADLESS=1 (or true),
 *  the verb's --headless, and the setting {@code app = never} for a server that happens to have a desktop. */
public final class Desktop {

    /** What the machine says, injectable so the rules can be tried on any machine. */
    public record Facts(String os, Map<String, String> env, IntSupplier windowsSession, Supplier<String> macManager) {

        public static Facts real() {
            return new Facts(System.getProperty("os.name", ""), System.getenv(), Desktop::windowsSessionId, Desktop::macManagerName);
        }
    }

    public static boolean available() {
        return available(Facts.real(), false, null);
    }

    /** {@code headless}: the verb's flag; {@code setting}: the {@code app} setting (auto, never or null). */
    public static boolean available(Facts f, boolean headless, String setting) {
        if (headless || "never".equalsIgnoreCase(setting == null ? "" : setting.strip())) return false;
        var forced = f.env().get("CFUCLI_HEADLESS");
        if (forced != null && (forced.equals("1") || forced.equalsIgnoreCase("true"))) return false;
        var os = f.os().toLowerCase(Locale.ROOT);
        if (os.contains("win")) return f.windowsSession().getAsInt() > 0;
        if (os.contains("mac")) {
            var sid = f.env().get("SECURITYSESSIONID");
            return sid != null && !sid.isBlank() || "Aqua".equals(f.macManager().get());
        }
        return present(f.env().get("DISPLAY")) || present(f.env().get("WAYLAND_DISPLAY"));
    }

    static boolean present(String v) {
        return v != null && !v.isBlank();
    }

    /** The Windows session of this process: 0 is the services session, where no window is ever seen; -1 when unknown (taken as a desktop). */
    static int windowsSessionId() {
        try (var arena = Arena.ofConfined()) {
            var kernel = SymbolLookup.libraryLookup("kernel32", arena);
            var handle = Linker.nativeLinker().downcallHandle(kernel.find("ProcessIdToSessionId").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            var out = arena.allocate(ValueLayout.JAVA_INT);
            var ok = (int) handle.invoke((int) ProcessHandle.current().pid(), out);
            return ok == 0 ? 1 : out.get(ValueLayout.JAVA_INT, 0);
        } catch (Throwable e) {
            return 1;
        }
    }

    static String macManagerName() {
        try {
            var p = new ProcessBuilder("launchctl", "managername").redirectErrorStream(true).start();
            var out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
            p.waitFor(5, TimeUnit.SECONDS);
            return out;
        } catch (IOException | InterruptedException e) {
            return "";
        }
    }

    private Desktop() {}
}
