package cfucli.relay;

import module java.base;

import static cfucli.relay.RelayRoundTrip.*;

/** What {@link RelayRoundTrip} does for Upstash, against the Cloudflare Worker - plus the thing
 *  only this transport has: a read parked on the server and woken by an append from a different
 *  connection. Run with (base URL optional, default a local {@code wrangler dev}):
 *  mvn exec:java -Dexec.mainClass=cfucli.relay.WorkerRoundTrip -Dexec.classpathScope=test -pl relay -Dexec.args=http://127.0.0.1:8787 */
public final class WorkerRoundTrip {

    public static void main(String[] args) throws Exception {
        var base = args.length > 0 ? args[0] : "http://127.0.0.1:8787";
        say("worker     : " + base);
        // The relay admits signed-in machines only: a local wrangler dev signs this home in by its dev
        // route; a deployed Worker needs a real `cfucli login` in the home this probe runs with.
        if (base.contains("127.0.0.1") || base.contains("localhost")) DevSignIn.ensure(base, "probe@example.org");
        say("signed in  : " + AccountStore.load().map(Account::email).orElse("NO - the relay will refuse"));
        var t0 = System.nanoTime();
        try (var t = WorkerTransport.open(base); var other = WorkerTransport.open(base)) {
            t.ping();
            say("health     : ok (" + ms(t0) + " ms)");
            var sessionId = Ids.newSessionId();
            var password = Ids.newPassword();
            say("session    : " + Ids.prettySessionId(sessionId));
            try {
                streamOps(t, sessionId);
                var scratch = Ids.newSessionId();
                try {
                    parkedRead(t, other, scratch);
                } finally {
                    Sessions.purge(t, scratch);
                }
                globalKeys(t);
                session(t, sessionId, password);
                say("");
                say("ALL CHECKS PASSED");
            } finally {
                Sessions.purge(t, sessionId);
            }
        }
    }

    static void streamOps(WorkerTransport t, String sid) {
        var s = Channels.stream(sid, Direction.HOST_TO_VIEWER);
        check(RelayTransport.FIRST_ID.equals(t.lastId(s)), "empty stream lastId was " + t.lastId(s));
        var a = t.append(s, "one".getBytes(StandardCharsets.UTF_8), 1000);
        var b = t.append(s, "two".getBytes(StandardCharsets.UTF_8), 1000);
        check(b.equals(t.lastId(s)), "lastId " + t.lastId(s) + " is not the newest append " + b);
        var all = t.read(s, RelayTransport.FIRST_ID, 10, Duration.ZERO);
        check(all.size() == 2 && "one".equals(new String(all.get(0).payload(), StandardCharsets.UTF_8)), "read back " + all.size());
        t.trim(s, a);
        var left = t.read(s, RelayTransport.FIRST_ID, 10, Duration.ZERO);
        check(left.size() == 1 && b.equals(left.getFirst().id()), "trim left " + left.size());
        var t1 = System.nanoTime();
        var none = t.read(s, b, 10, Duration.ofSeconds(2));
        check(none.isEmpty(), "a read past the end returned " + none.size());
        say("streams    : append/lastId/read/trim ok; empty parked read gave up after " + ms(t1) + " ms");
        var m = Channels.meta(sid);
        var first = Meta.stamp(Instant.now().minusSeconds(30));
        var newer = Meta.stamp(Instant.now());
        t.putMeta(m, Map.of("a", "1", Meta.LAST_BEAT, first), Duration.ofMinutes(5));
        t.putMeta(m, Map.of(Meta.LAST_BEAT, newer), null);
        var meta = t.getMeta(m);
        check("1".equals(meta.get("a")) && newer.equals(meta.get(Meta.LAST_BEAT)), "meta " + meta);
        check(t.ttl(m) == -1, "ttl of a live key " + t.ttl(m));
        t.delete(m, s);
        check(t.getMeta(m).isEmpty() && t.ttl(m) == -2, "delete left " + t.getMeta(m));
        say("meta       : merge, beat-only update, ttl, delete ok");
    }

    /** A viewer blocks on one socket; the host appends on another. The answer must come from the
     *  append, not from the read's timeout. */
    static void parkedRead(WorkerTransport viewer, WorkerTransport host, String sid) throws Exception {
        var s = Channels.stream(sid, Direction.VIEWER_TO_HOST);
        var from = viewer.lastId(s);
        var got = CompletableFuture.supplyAsync(() -> viewer.read(s, from, 10, Duration.ofSeconds(15)));
        Thread.sleep(1000);
        var t1 = System.nanoTime();
        host.append(s, "wake".getBytes(StandardCharsets.UTF_8), 1000);
        var records = got.get(20, TimeUnit.SECONDS);
        var woke = ms(t1);
        check(records.size() == 1 && "wake".equals(new String(records.getFirst().payload(), StandardCharsets.UTF_8)),
                "parked read returned " + records.size() + " records");
        check(Long.parseLong(woke) < 5000, "parked read took " + woke + " ms - that is the timeout, not the push");
        say("parked     : woken by an append from another connection in " + woke + " ms");
    }

    static void globalKeys(WorkerTransport t) {
        try {
            t.getMeta(Channels.presence());
            throw new AssertionError("a global key was accepted");
        } catch (UnsupportedOperationException e) {
            say("global key : refused (" + e.getMessage() + ")");
        }
    }

    /** The real handshake and RelayLink over the Worker, as RelayRoundTrip runs them on Upstash. */
    static void session(WorkerTransport t, String sid, String password) throws Exception {
        var host = HostIdentity.create(sid, password);
        Handshake.announce(t, host, "worker-probe-host", "cmd.exe");
        var t1 = System.nanoTime();
        var viewerKeys = Handshake.join(t, sid, password);
        var arrival = Handshake.awaitViewer(t, host, null, Duration.ofSeconds(10));
        check(arrival != null, "host never saw the viewer");
        say("handshake  : agreed in " + ms(t1) + " ms");
        try (var hostLink = new RelayLink(t, sid, Role.HOST, arrival.keys(), RelayTransport.FIRST_ID);
             var viewLink = new RelayLink(t, sid, Role.VIEWER, viewerKeys, RelayTransport.FIRST_ID)) {
            var atViewer = new ArrayBlockingQueue<Frame>(16);
            var atHost = new ArrayBlockingQueue<Frame>(16);
            viewLink.start(atViewer::add, e -> say("viewer err : " + e));
            hostLink.start(atHost::add, e -> say("host err   : " + e));
            var t2 = System.nanoTime();
            hostLink.send(FrameType.OUTPUT, "C:\\>");
            var got = atViewer.poll(20, TimeUnit.SECONDS);
            check(got != null && "C:\\>".equals(got.asText()), "viewer received " + got);
            say("host->view : " + ms(t2) + " ms");
            var t3 = System.nanoTime();
            viewLink.send(FrameType.INPUT, "dir /b\r\n");
            var back = atHost.poll(20, TimeUnit.SECONDS);
            check(back != null && "dir /b\r\n".equals(back.asText()), "host received " + back);
            say("view->host : " + ms(t3) + " ms");
            var big = "x".repeat(64_000);
            hostLink.send(FrameType.OUTPUT, big);
            var bulk = atViewer.poll(30, TimeUnit.SECONDS);
            check(bulk != null && big.equals(bulk.asText()), "64KB frame did not survive");
            var unicode = "Paramashiva नित्यानन्द — ok";
            hostLink.send(FrameType.OUTPUT, unicode);
            var uni = atViewer.poll(20, TimeUnit.SECONDS);
            check(uni != null && unicode.equals(uni.asText()), "unicode mangled: " + (uni == null ? null : codepoints(uni.asText())));
            say("frames     : 64KB and unicode intact");
        }
        say("wrong pw   : " + attemptWrongPassword(t, sid));
        Sessions.end(t, sid);
        say("after end  : " + Sessions.status(t, sid).state());
    }

    private WorkerRoundTrip() {}
}
