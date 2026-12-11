package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import leasegate.core.ConsumerServer;
import leasegate.core.access.ProcessTree;
import leasegate.transport.FrameIo;

/** The node's door: leasegate's user-only pipe or socket, the caller named by the kernel, one
 *  request per connection, each on its own thread, and every request past the gate first.
 *  <p>
 *  Its own thread matters: a blocking exec can take minutes, and serving requests one at a time
 *  would mean nobody could ask for status - or press the lock - while a command was running. A
 *  call waiting on a human in the approval window blocks only its own thread too. */
public final class NodeServer implements AutoCloseable {

    final String node;
    final NodeService service;
    final String endpoint;
    final ConsumerServer server;
    final LegacyPort legacy;
    final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        var t = new Thread(r, "node-req");
        t.setDaemon(true);
        return t;
    });

    final CountDownLatch finished = new CountDownLatch(1);

    volatile boolean running = true;

    NodeServer(String node, NodeService service, String endpoint, ConsumerServer server, LegacyPort legacy) {
        this.node = node;
        this.service = service;
        this.endpoint = endpoint;
        this.server = server;
        this.legacy = legacy;
    }

    public static NodeServer start(String node, NodeService service) {
        return start(node, service, null);
    }

    /** {@code kind}: what this node is, written to its port file for a caller to read (NodeInfo.APP or HEADLESS). */
    public static NodeServer start(String node, NodeService service, String kind) {
        var endpoint = NodeEndpoint.of(node);
        var server = new NodeServer(node, service, endpoint, NodeEndpoint.serve(endpoint), LegacyPort.open());
        new NodeInfo(node, server.legacy.port(), ProcessHandle.current().pid(), System.currentTimeMillis(), endpoint, NodeInfo.ownStart(), kind).write();
        service.onShutdown(server::close);
        Thread.ofPlatform().name("node-accept").daemon().start(server::accept);
        return server;
    }

    public String endpoint() {
        return endpoint;
    }

    void accept() {
        while (running) {
            try {
                var a = server.accept();
                if (!running) {
                    a.io().close();
                    return;
                }
                workers.submit(() -> serve(a));
            } catch (RuntimeException e) {
                if (running) System.err.println("[node] accept failed: " + e.getMessage());
            }
        }
    }

    void serve(ConsumerServer.Accepted a) {
        try (var io = a.io()) {
            var frame = io.readFrame();
            if (frame == null) return;
            if (frame.contains("\"approver\"") && "approver".equals(Wire.parse(frame).path("verb").asText())) {
                approver(a, io, Wire.parse(frame).path("args").path("proofs").asBoolean(false));
                return;
            }
            if (frame.contains("\"vaultKey\"") && "vaultKey".equals(Wire.parse(frame).path("verb").asText())) {
                io.writeFrame(Wire.line(VaultHandover.answer(service, a.peer())));
                return;
            }
            if (frame.contains("\"windowStarted\"") && "windowStarted".equals(Wire.parse(frame).path("verb").asText())) {
                io.writeFrame(Wire.line(VaultHandover.started(service, a.peer(), Wire.parse(frame).path("args"))));
                return;
            }
            io.writeFrame(Wire.line(handle(a, frame, io)));
        } catch (Throwable t) {
            // A connection dropped with no answer at all is the "looked healthy and silently did
            // nothing" failure this whole tool exists to avoid - so even something handle()
            // itself did not expect gets logged here, not swallowed by the executor.
            System.err.println("[node] serve() failed for pid " + a.peer().pid() + ": " + t);
        }
    }

    ObjectNode handle(ConsumerServer.Accepted a, String frame, FrameIo io) {
        try {
            var req = Wire.parse(frame);
            var verb = req.path("verb").asText("");
            var args = req.get("args");
            var lease = req.get("lease");
            var raw = memo(() -> ProcessTree.rawChain(a.peer().pid()));
            var verdict = service.gate.admit(a.peer(), raw, verb, args, lease,
                    () -> io.writeFrame(Wire.line(Wire.obj().put("waiting", "approval in the cfucli window"))));
            if (verdict instanceof Verdict.Refuse r) return Wire.fail(r.message()).put("code", r.code());
            var result = service.dispatch(verb, args);
            // A window reads this to know whether it must ask the passphrase once to be let in.
            if (verb.equals("vault") && result instanceof ObjectNode o)
                o.put("trusted", service.gate.trustedWindow(a.peer()));
            if (verb.equals("vault") && Wire.str(args, "do", "").equals("verify")) service.gate.proved(a.peer());
            if (verb.equals("unlock") && !Wire.str(args, "passphrase", "").isEmpty())
                service.gate.unlockedBy(a.peer(), raw.get(), Wire.bool(lease, "window", false));
            return Wire.ok(result);
        } catch (Throwable e) {
            return Wire.fail(message(e));
        }
    }

    /** A window offering to approve for this node: only one this node trusts, and only while its
     *  connection stays open. */
    void approver(ConsumerServer.Accepted a, FrameIo io, boolean knowsProofs) {
        if (!service.gate.trustedWindow(a.peer())) {
            io.writeFrame(Wire.line(Wire.fail("only a cfucli window let in with the passphrase can approve for this node")
                    .put("code", Verdict.PASSPHRASE)));
            return;
        }
        var remote = new RemoteApprover(io, since -> service.gate.provedSince(a.peer(), since), knowsProofs);
        service.gate.approver(remote);
        try {
            io.writeFrame(Wire.line(Wire.ok(Wire.obj().put("approver", true))));
            remote.run();
        } finally {
            service.gate.dropApprover(remote);
        }
    }

    static Supplier<List<ProcessTree.RawLink>> memo(Supplier<List<ProcessTree.RawLink>> s) {
        var held = new AtomicReference<List<ProcessTree.RawLink>>();
        return () -> held.updateAndGet(v -> v != null ? v : s.get());
    }

    static String message(Throwable e) {
        var m = e.getMessage();
        return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
    }

    /** Waits for the close to FINISH, not to begin. Polling the running flag returned the moment
     *  close set it, which let the main thread walk out while the store was still being shut. */
    public void awaitShutdown() {
        try {
            finished.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        if (!running) return;
        running = false;
        try {
            wakeAccept();
            if (server instanceof AutoCloseable c) closeQuietly(c);
            legacy.close();
            workers.shutdownNow();
            NodeInfo.read(node).filter(i -> i.pid() == ProcessHandle.current().pid()).ifPresent(i -> NodeInfo.remove(node));
            service.close();
        } finally {
            finished.countDown();
        }
    }

    /** The accept thread blocks in the kernel; a connection of our own lets it see the flag. A
     *  second one takes the pipe instance the server opened for the next caller, so nobody can
     *  connect to it later and wait forever for an answer that no thread will give. */
    void wakeAccept() {
        for (var i = 0; i < 2; i++) {
            try (var io = NodeEndpoint.connectUnchecked(endpoint)) {
                io.writeFrame("{}");
            } catch (RuntimeException ignored) {
            }
        }
    }

    static void closeQuietly(AutoCloseable c) {
        try {
            c.close();
        } catch (Exception ignored) {
        }
    }
}
