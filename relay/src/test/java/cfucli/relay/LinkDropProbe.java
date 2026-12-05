package cfucli.relay;

import module java.base;

import static cfucli.relay.RelayRoundTrip.*;

/** Two ends of one session over the Worker, both through a {@link FaultProxy}, each sending numbered
 *  frames while the proxy cuts and stalls the connections at random. Counts what each end got: every
 *  number must arrive exactly once and in order. Args: worker base, seconds, frames per second.
 *  mvn exec:java -Dexec.mainClass=cfucli.relay.LinkDropProbe -Dexec.classpathScope=test -pl relay -Dexec.args="127.0.0.1:8787 120 20" */
public final class LinkDropProbe {

    public static void main(String[] args) throws Exception {
        var target = (args.length > 0 ? args[0] : "127.0.0.1:8787").split(":");
        DevSignIn.ensure("http://" + target[0] + ":" + target[1], "probe@example.org");
        var seconds = args.length > 1 ? Integer.parseInt(args[1]) : 60;
        var rate = args.length > 2 ? Integer.parseInt(args[2]) : 20;
        try (var proxy = new FaultProxy(0, target[0], Integer.parseInt(target[1]));
             var ht = WorkerTransport.open("http://127.0.0.1:" + proxy.port());
             var vt = WorkerTransport.open("http://127.0.0.1:" + proxy.port())) {
            var sid = Ids.newSessionId();
            var keys = SessionKeys.from(Ids.newPassword().getBytes(StandardCharsets.UTF_8), sid);
            var host = new Tally("host");
            var viewer = new Tally("viewer");
            try (var hl = new RelayLink(ht, sid, Role.HOST, keys, RelayTransport.FIRST_ID);
                 var vl = new RelayLink(vt, sid, Role.VIEWER, keys, RelayTransport.FIRST_ID)) {
                hl.start(f -> host.got(f), e -> host.error(e));
                vl.start(f -> viewer.got(f), e -> viewer.error(e));
                var faults = Thread.ofPlatform().daemon().start(() -> chaos(proxy, seconds));
                var hs = Thread.ofPlatform().start(() -> pump(hl, host, seconds, rate));
                var vs = Thread.ofPlatform().start(() -> pump(vl, viewer, seconds, rate));
                hs.join();
                vs.join();
                faults.interrupt();
                proxy.stall(false);
                say("draining ...");
                var until = System.nanoTime() + Duration.ofSeconds(60).toNanos();
                while (System.nanoTime() < until && (viewer.received.size() < host.sent.get() || host.received.size() < viewer.sent.get())) Thread.sleep(200);
            } finally {
                Sessions.purge(ht, sid);
            }
            var ok = host.report(viewer.sent.get()) & viewer.report(host.sent.get());
            say("proxy: " + proxy.command("status"));
            say(ok ? "NO FRAME LOST OR DUPLICATED" : "FRAMES LOST OR DUPLICATED");
            System.exit(ok ? 0 : 1);
        }
    }

    static void pump(RelayLink link, Tally t, int seconds, int rate) {
        var end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        var n = 0L;
        while (System.nanoTime() < end) {
            try {
                link.send(FrameType.OUTPUT, Long.toString(n));
                n++;
                t.sent.set(n);
            } catch (RuntimeException e) {
                t.sendErrors.incrementAndGet();
                t.error(e);
            }
            backOff(Duration.ofMillis(1000 / rate));
        }
    }

    static void chaos(FaultProxy p, int seconds) {
        var rnd = new Random();
        try {
            while (true) {
                Thread.sleep(3000 + rnd.nextInt(7000));
                if (rnd.nextBoolean()) {
                    say("  fault: cut");
                    p.cut();
                } else {
                    var ms = 2000 + rnd.nextInt(25000);
                    say("  fault: stall " + ms + " ms");
                    p.stall(true);
                    Thread.sleep(ms);
                    p.stall(false);
                    p.cut();
                }
            }
        } catch (InterruptedException e) {
            p.stall(false);
        }
    }

    static void backOff(Duration d) {
        RelayLink.backOff(d);
    }
}
