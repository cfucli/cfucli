package cfucli.relay;

import module java.base;
import cfucli.warren.wormhole.WormholeException;
import cfucli.warren.wormhole.session.Postbox;

/** warren's mailbox, carried on two streams of the session's own relay (the Worker, or Upstash).
 *  <p>
 *  It stays on the relay for the whole visit, never on the link warren builds: when that link
 *  drops, this is the path the two ends use to build the next one. Messages are already sealed by
 *  warren with the visit's key, so the relay sees only side, phase name and ciphertext.
 *  <p>
 *  Sending goes through a queue and a thread of its own that retries until the relay answers, so a
 *  relay hiccup in the middle of a network change delays a message instead of losing it. */
public final class SessionPostbox implements Postbox, AutoCloseable {

    static final Duration BLOCK = Duration.ofSeconds(20), RETRY = Duration.ofSeconds(2);
    static final long MAX_ENTRIES = 2_000;

    final RelayTransport relay;
    final String out, in, side = HexFormat.of().formatHex(new SecureRandom().generateSeed(5));
    final BlockingQueue<byte[]> outbox = new LinkedBlockingQueue<>();
    final Deque<Map<String, Object>> ready = new ArrayDeque<>();
    final Thread sender;
    String cursor = RelayTransport.FIRST_ID;
    volatile boolean closed;

    public SessionPostbox(RelayTransport relay, String sessionId, byte[] sharedKey, Role role) {
        this.relay = relay;
        var tag = WarrenKeys.tag(sharedKey);
        out = Channels.warren(sessionId, tag, role.outbound());
        in = Channels.warren(sessionId, tag, role.inbound());
        sender = Thread.ofVirtual().name("warren postbox " + role.wire()).start(this::sendLoop);
    }

    @Override
    public String side() {
        return side;
    }

    @Override
    public void add(String phase, byte[] body) throws WormholeException {
        if (closed) throw new WormholeException("the session's mailbox is closed");
        var m = LocalWire.obj().put("side", side).put("phase", phase).put("body", HexFormat.of().formatHex(body));
        outbox.add(LocalWire.line(m).getBytes(StandardCharsets.UTF_8));
    }

    void sendLoop() {
        var first = true;
        while (!closed) {
            try {
                var m = outbox.take();
                while (!closed && !append(m)) Thread.sleep(RETRY);
                if (first) relay.touch(out, Meta.STREAM_TTL);
                first = false;
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException ignored) {
            }
        }
    }

    boolean append(byte[] m) {
        try {
            relay.append(out, m, MAX_ENTRIES);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public synchronized Map<String, Object> next() throws WormholeException, InterruptedException {
        while (ready.isEmpty()) {
            if (closed) throw new WormholeException("the session's mailbox is closed");
            try {
                for (var r : relay.read(in, cursor, 32, BLOCK)) {
                    cursor = r.id();
                    ready.add(message(r.payload()));
                }
            } catch (IOException | RuntimeException e) {
                if (closed) throw new WormholeException("the session's mailbox is closed");
                Thread.sleep(RETRY);
            }
        }
        return ready.poll();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> message(byte[] json) throws IOException {
        return LocalWire.JSON.readValue(json, Map.class);
    }

    @Override
    public void close() {
        closed = true;
        sender.interrupt();
        try {
            relay.delete(out);
        } catch (RuntimeException ignored) {
        }
    }
}
