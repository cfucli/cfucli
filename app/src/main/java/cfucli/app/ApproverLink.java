package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.*;
import leasegate.core.access.*;
import leasegate.transport.FrameIo;

/** The main window approving for a node in another process. Once the node trusts this window (it
 *  proved the passphrase once), the window keeps one connection open; the node sends each request
 *  that needs a human, the window shows leasegate's window and answers on the same connection. If
 *  the node restarts, the link comes back by itself; while it is down the node has no approver,
 *  and callers are asked the passphrase in their own terminal instead. */
final class ApproverLink {

    final Supplier<String> node;
    final AtomicBoolean started = new AtomicBoolean();
    volatile boolean connected;

    ApproverLink(Supplier<String> node) {
        this.node = node;
    }

    volatile Thread thread;

    void start() {
        if (started.compareAndSet(false, true)) thread = Thread.ofPlatform().name("approver-link").daemon().start(this::loop);
    }

    /** Try again now rather than at the next turn: the window was just let in. */
    void kick() {
        var t = thread;
        if (t != null && !connected) java.util.concurrent.locks.LockSupport.unpark(t);
    }

    boolean connected() {
        return connected;
    }

    void loop() {
        while (true) {
            try {
                serveOnce();
            } catch (RuntimeException e) {
                connected = false;
            }
            java.util.concurrent.locks.LockSupport.parkNanos(3_000_000_000L);
            if (Thread.interrupted()) return;
        }
    }

    void serveOnce() {
        var name = node.get();
        if (name == null) return;
        var info = NodeInfo.read(name).filter(NodeInfo::processAlive).filter(i -> !i.older());
        if (info.isEmpty()) return;
        var fx = new FxApprover(name, p -> verify(name, p));
        try (var io = NodeEndpoint.connect(info.get())) {
            io.writeFrame(Wire.line(Wire.request("approver", Map.of("proofs", true))));
            var first = io.readFrame();
            if (first == null || !Wire.parse(first).path("ok").asBoolean(false)) return;
            connected = true;
            for (var line = io.readFrame(); line != null; line = io.readFrame()) {
                var ask = Wire.parse(line);
                Thread.ofPlatform().name("approver-ask").daemon().start(() -> reply(io, ask, fx));
            }
        } finally {
            connected = false;
        }
    }

    static void reply(FrameIo io, JsonNode ask, Approver fx) {
        var id = ApprovalWire.id(ask);
        JsonNode answer;
        try {
            answer = answer(ask, fx).orElse(ApprovalWire.refused(id));
        } catch (RuntimeException e) {
            answer = ApprovalWire.refused(id);
        }
        synchronized (io) {
            io.writeFrame(Wire.line(answer));
        }
    }

    /** The request rebuilt from what the node sent, the chain decorated by this window's own look at
     *  the process tree, and the human's answer. */
    static Optional<JsonNode> answer(JsonNode ask, Approver fx) {
        var id = ApprovalWire.id(ask);
        if (ApprovalWire.kind(ask).equals("knock"))
            return Optional.of(ApprovalWire.granted(id, fx.knock(ask.path("contact").asText(), ask.path("detail").asText(), ask.path("unverified").asBoolean(false),
                    java.time.Duration.ofSeconds(ask.path("seconds").asLong(FxConsentGate.LIMIT.toSeconds())))));
        if (ApprovalWire.kind(ask).equals("allow"))
            return Optional.of(ApprovalWire.allowed(id, fx.allow(ask.path("session").asText(), ask.path("detail").asText())));
        if (ApprovalWire.kind(ask).equals("record"))
            return Optional.of(ApprovalWire.recorded(id, fx.record(ask.path("who").asText(), ask.path("detail").asText())));
        var tree = ProcessTree.snapshot();
        var client = ApprovalWire.client(ask);
        var scope = ApprovalWire.scope(ask);
        if (ApprovalWire.kind(ask).equals("trust")) {
            var target = tree.decorate(List.of(ApprovalWire.raw(ask.path("target")))).getFirst();
            return fx.trust(new TrustApproval.Request<>(client, target, scope, ApprovalWire.app(ask)))
                    .map(d -> ApprovalWire.approved(id, target.pid(), d.minutes()));
        }
        var chain = tree.decorate(ApprovalWire.chain(ask));
        return fx.attest(new Approval.Request<>(Approval.Kind.ATTESTED, client, chain, tree, scope, ApprovalWire.app(ask), null, null))
                .map(d -> ApprovalWire.approved(id, d.anchor().pid(), d.durationMinutes()));
    }

    static boolean verify(String node, String passphrase) {
        try {
            new NodeClient(node).asWindow().call("vault", Map.of("do", "verify", "passphrase", passphrase), Duration.ofMinutes(1));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
