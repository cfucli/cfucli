package cfucli.app;

import module java.base;
import java.lang.foreign.*;
import cfucli.relay.Home;

/** One main window per home. Closing the window only hides it (the tray keeps it), so a person who opens cfucli again
 *  from the desktop shortcut or the Start menu started a second window process: a second tray icon, and the passphrase
 *  again to let that window in, though the vault was open all along (2026-12-09: "asking password just too often").
 *  Now the second start asks the first to show itself and ends.
 *  <p>
 *  The first holds a lock on run/window.lock and answers on a loopback port named in run/window.port with a token, so
 *  only a process that can read this home's files can ask; asking does nothing but show the window. When the holder
 *  does not answer, the second start goes on as before rather than leave the person with nothing. */
final class OneWindow {

    static FileChannel channel;
    static FileLock lock;

    /** Started as the main window: nothing on the command line (a double-click, the shortcut), or the tray role. */
    static boolean isMain(String[] args) {
        return args.length == 0 || Arrays.stream(args).allMatch(a -> List.of("--tray", "tray", "--background").contains(a));
    }

    /** True when another main window of this home took the request and showed itself: this process then has nothing to do. */
    static boolean showOther() {
        return showOther(true);
    }

    static boolean showOther(boolean show) {
        try {
            var ch = FileChannel.open(Home.subdir("run").resolve("window.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            var l = ch.tryLock();
            if (l != null) {
                channel = ch;
                lock = l;
                return false;
            }
            ch.close();
        } catch (OverlappingFileLockException | IOException e) {
            return false;
        }
        return !show || ask();
    }

    static boolean ask() {
        try {
            var parts = Files.readString(Home.subdir("run").resolve("window.port")).strip().split(" ");
            allowForeground(Long.parseLong(parts[2]));
            try (var s = new Socket()) {
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Integer.parseInt(parts[0])), 2000);
                s.setSoTimeout(5000);
                s.getOutputStream().write(("show " + parts[1] + "\n").getBytes(StandardCharsets.UTF_8));
                s.getOutputStream().flush();
                var reply = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                return "ok".equals(reply);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[cfucli-app] the cfucli window already open did not answer (" + e.getMessage() + "); opening another");
            return false;
        }
    }

    /** Called by the holder: answers "show" from the next start of cfucli. */
    static void serve(Runnable show) {
        if (lock == null) return;
        try {
            var server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            var bytes = new byte[16];
            new SecureRandom().nextBytes(bytes);
            var token = HexFormat.of().formatHex(bytes);
            Files.writeString(Home.subdir("run").resolve("window.port"),
                    server.getLocalPort() + " " + token + " " + ProcessHandle.current().pid() + "\n");
            Thread.ofPlatform().name("one-window").daemon().start(() -> {
                while (true) {
                    try (var s = server.accept()) {
                        s.setSoTimeout(3000);
                        var line = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                        var ok = ("show " + token).equals(line);
                        if (ok) show.run();
                        s.getOutputStream().write((ok ? "ok\n" : "no\n").getBytes(StandardCharsets.UTF_8));
                    } catch (IOException e) {
                        if (server.isClosed()) return;
                    }
                }
            });
        } catch (IOException e) {
            System.err.println("[cfucli-app] a second start of cfucli will open its own window: " + e.getMessage());
        }
    }

    /** Windows lets a process bring its window to the front only when the one the person just started allows it. */
    static void allowForeground(long pid) {
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        try (var arena = Arena.ofConfined()) {
            var allow = Linker.nativeLinker().downcallHandle(SymbolLookup.libraryLookup("user32", arena).find("AllowSetForegroundWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            var ignored = (int) allow.invoke((int) pid);
        } catch (Throwable e) {
            // the window still shows; it may only flash in the taskbar
        }
    }

    private OneWindow() {}
}
