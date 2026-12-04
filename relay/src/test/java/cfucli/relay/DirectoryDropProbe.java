package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

import static cfucli.relay.DirectoryRoundTrip.*;

/** The directory socket through dropped connections, against a Worker started with DEV_AUTH. Each
 *  machine has its own {@link FaultProxy}. (1) A's socket stalls silently: how long until A notices,
 *  reconnects and B sees it online again. (2) B's socket is cut just as A answers B's request: B must
 *  still get the reply, exactly once, from the copy the server keeps. Arg: worker host:port. */
public final class DirectoryDropProbe {

    public static void main(String[] args) throws Exception {
        var t = (args.length > 0 ? args[0] : "127.0.0.1:8787").split(":");
        var tag = Long.toString(System.nanoTime(), 36);
        try (var pa = new FaultProxy(0, t[0], Integer.parseInt(t[1])); var pb = new FaultProxy(0, t[0], Integer.parseInt(t[1]))) {
            var a = signIn("http://127.0.0.1:" + pa.port(), "da-" + tag + "@example.org", "da-box");
            var b = signIn("http://127.0.0.1:" + pb.port(), "db-" + tag + "@example.org", "db-box");
            var aEvents = new LinkedBlockingQueue<JsonNode>();
            var bEvents = new LinkedBlockingQueue<JsonNode>();
            var da = new AtomicReference<>(Directory.open(a, aEvents::add));
            var db = Directory.open(b, bEvents::add);
            da.get().call("groupCreate", LocalWire.obj().put("name", "g-" + tag));
            var code = da.get().call("invite", LocalWire.obj().put("group", "g-" + tag)).path("code").asText();
            db.call("join", LocalWire.obj().put("code", code));
            check(onlineFor(db), "B sees A online");

            pa.stall(true);
            var t0 = System.nanoTime();
            while (da.get().alive()) {
                da.get().keepAlive();
                Thread.sleep(Directory.KEEP_ALIVE.toMillis());
            }
            var noticed = (System.nanoTime() - t0) / 1_000_000_000;
            pa.cut();
            pa.stall(false);
            da.get().close();
            da.set(Directory.open(a, aEvents::add));
            check(onlineFor(db), "A noticed the silent drop after " + noticed + " s (keep-alive every "
                    + Directory.KEEP_ALIVE.toSeconds() + " s) and is online again");

            var req = db.call("request", LocalWire.obj().put("to", a.email())).path("requestId").asText();
            check(aEvents.poll(5, TimeUnit.SECONDS) != null, "A rang");
            pb.refuse(true);
            pb.cut();
            da.get().call("answer", LocalWire.obj().put("requestId", req).put("accept", true)
                    .put("sessionId", "123456789").put("password", "secret"));
            var pushed = bEvents.poll(3, TimeUnit.SECONDS);
            check(pushed == null, "the pushed reply was lost with B's socket");
            pb.refuse(false);
            db.close();
            db = Directory.open(b, bEvents::add);
            var kept = db.call("reply", LocalWire.obj().put("requestId", req)).path("reply");
            check(kept.path("accepted").asBoolean() && "123456789".equals(kept.path("sessionId").asText()), "B fetched the kept reply: " + kept);
            check(bEvents.poll(2, TimeUnit.SECONDS) == null, "and it was not delivered a second time");

            da.get().call("deleteAccount");
            db.call("deleteAccount");
            da.get().close();
            db.close();
        }
        System.out.println("ALL CHECKS PASSED");
    }

    static boolean onlineFor(Directory d) throws InterruptedException {
        for (var i = 0; i < 20; i++) {
            var p = d.call("online").path("people");
            if (p.size() == 1 && p.get(0).path("online").asBoolean()) return true;
            Thread.sleep(500);
        }
        return false;
    }
}
