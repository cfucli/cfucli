package cfucli.relay;

import module java.base;

/** A TCP proxy between a client and a local Worker that misbehaves on command, so a dropped,
 *  stalled or slow connection can be reproduced without touching the network.
 *  <ul>
 *  <li>{@code cut}: close every open connection at once, as a Worker redeploy or a Wi-Fi change does.</li>
 *  <li>{@code stall}: keep the connections open but forward nothing, as a sleeping laptop or a NAT
 *      that forgot the mapping does. {@code unstall} resumes them.</li>
 *  <li>{@code refuse}: turn new connections away (Worker unreachable); {@code accept} undoes it.</li>
 *  <li>{@code slow <ms>}: delay every forwarded chunk.</li>
 *  </ul>
 *  Run alone: {@code FaultProxy <listen> <targetHost:port> <controlPort>}; a control connection
 *  takes one command per line. Or use it in process, as the probes do. */
public final class FaultProxy implements AutoCloseable {

    final ServerSocket server;
    final String host;
    final int port;
    final Set<Socket> open = ConcurrentHashMap.newKeySet();
    final AtomicLong accepted = new AtomicLong(), cuts = new AtomicLong();

    volatile boolean stalled, refusing, closed;
    volatile long slowMs;

    public FaultProxy(int listen, String host, int port) throws IOException {
        this.server = new ServerSocket(listen, 50, InetAddress.getLoopbackAddress());
        this.host = host;
        this.port = port;
        Thread.ofPlatform().daemon().name("fault-accept").start(this::acceptLoop);
    }

    public int port() {
        return server.getLocalPort();
    }

    public long accepted() {
        return accepted.get();
    }

    public int openConnections() {
        return open.size() / 2;
    }

    public void cut() {
        cuts.incrementAndGet();
        open.forEach(FaultProxy::quietClose);
        open.clear();
    }

    public void stall(boolean on) {
        stalled = on;
    }

    public void refuse(boolean on) {
        refusing = on;
    }

    public void slow(long ms) {
        slowMs = ms;
    }

    void acceptLoop() {
        while (!closed) {
            try {
                var c = server.accept();
                if (refusing) {
                    quietClose(c);
                    continue;
                }
                accepted.incrementAndGet();
                var u = new Socket(host, port);
                c.setTcpNoDelay(true);
                u.setTcpNoDelay(true);
                open.add(c);
                open.add(u);
                pipe(c, u);
                pipe(u, c);
            } catch (IOException e) {
                if (closed) return;
            }
        }
    }

    void pipe(Socket from, Socket to) {
        Thread.ofPlatform().daemon().name("fault-pipe").start(() -> {
            var buf = new byte[16 * 1024];
            try (var in = from.getInputStream(); var out = to.getOutputStream()) {
                for (int n; (n = in.read(buf)) >= 0; ) {
                    while (stalled && !from.isClosed()) Thread.sleep(50);
                    if (slowMs > 0) Thread.sleep(slowMs);
                    out.write(buf, 0, n);
                    out.flush();
                }
            } catch (IOException | InterruptedException ignored) {
            } finally {
                open.remove(from);
                open.remove(to);
                quietClose(from);
                quietClose(to);
            }
        });
    }

    static void quietClose(Closeable s) {
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    public String command(String line) {
        var p = line.trim().split("\\s+");
        switch (p[0]) {
            case "cut" -> cut();
            case "stall" -> stall(true);
            case "unstall" -> stall(false);
            case "refuse" -> refuse(true);
            case "accept" -> refuse(false);
            case "slow" -> slow(p.length > 1 ? Long.parseLong(p[1]) : 0);
            case "status" -> {}
            default -> { return "unknown: " + line; }
        }
        return "ok open=" + openConnections() + " accepted=" + accepted() + " cuts=" + cuts.get()
                + " stalled=" + stalled + " refusing=" + refusing + " slowMs=" + slowMs;
    }

    @Override
    public void close() {
        closed = true;
        quietClose(server);
        cut();
    }

    public static void main(String[] args) throws Exception {
        var t = args[1].split(":");
        var proxy = new FaultProxy(Integer.parseInt(args[0]), t[0], Integer.parseInt(t[1]));
        System.out.println("fault proxy " + proxy.port() + " -> " + args[1] + ", control on " + args[2]);
        try (var control = new ServerSocket(Integer.parseInt(args[2]), 5, InetAddress.getLoopbackAddress())) {
            while (true) {
                try (var c = control.accept();
                     var in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                     var out = new PrintWriter(new OutputStreamWriter(c.getOutputStream(), StandardCharsets.UTF_8), true)) {
                    for (String line; (line = in.readLine()) != null; ) {
                        var answer = proxy.command(line);
                        System.out.println(line + " -> " + answer);
                        out.println(answer);
                    }
                }
            }
        }
    }
}
