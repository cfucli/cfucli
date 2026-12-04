package cfucli.node;

import module java.base;
import cfucli.relay.FaultProxy;

/** Small shared pieces of the soak: a control port for a proxy in another process, a log that is
 *  appended line by line so a crash keeps everything up to it, and the heap in use. */
final class SoakControl {

    static void serve(FaultProxy proxy, int port) throws IOException {
        var server = new ServerSocket(port, 5, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().daemon().start(() -> {
            while (true) {
                try (var c = server.accept();
                     var in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                     var out = new PrintWriter(new OutputStreamWriter(c.getOutputStream(), StandardCharsets.UTF_8), true)) {
                    for (String line; (line = in.readLine()) != null; ) out.println(proxy.command(line));
                } catch (IOException ignored) {
                }
            }
        });
    }

    static String send(int port, String command) {
        try (var s = new Socket(InetAddress.getLoopbackAddress(), port);
             var out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
             var in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            out.println(command);
            return in.readLine();
        } catch (IOException e) {
            return "control unreachable: " + e.getMessage();
        }
    }

    static synchronized void append(Path log, String line) {
        try {
            Files.writeString(log, line + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("cannot log: " + e);
        }
        System.out.println(line);
    }

    static long heapMb() {
        var r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) >> 20;
    }

    private SoakControl() {}
}
