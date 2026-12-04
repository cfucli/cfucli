package cfucli.relay;

import module java.base;
import cfucli.warren.wormhole.dilation.*;

/** The host's door for viewers that come over warren: a local store like the LAN one, served on
 *  dilation subchannels instead of a listening socket. The subchannel is already authenticated by
 *  the visit's key, so requests carry no token; a viewer still joins with the one-time password,
 *  exactly as through any other door. */
public final class WarrenDoor implements AutoCloseable {

    public static final String SUBPROTOCOL = "cfucli-local-v1";

    final LocalStore store = new LocalStore();
    final List<Dilation> served = new CopyOnWriteArrayList<>();
    volatile boolean closed;

    /** The host's own handle: in-process, and named for the path the viewer comes over. */
    public RelayTransport transport() {
        return new LocalTransport(store, false, "warren");
    }

    public void serve(Dilation d) {
        served.add(d);
        Thread.ofVirtual().name("warren door").start(() -> {
            try {
                while (!closed) {
                    var sc = d.accept(SUBPROTOCOL, Duration.ofSeconds(5));
                    if (sc != null) Thread.ofVirtual().name("warren door call").start(() -> answer(sc));
                    else if (!served.contains(d)) return;
                }
            } catch (InterruptedException ignored) {
            }
        });
    }

    public void stopServing(Dilation d) {
        served.remove(d);
    }

    void answer(Subchannel sc) {
        try (sc) {
            for (var m = sc.read(); m != null && !closed; m = sc.read()) {
                var res = LocalServer.handle(store, null, new String(m, StandardCharsets.UTF_8));
                sc.write(LocalWire.line(res).getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | InterruptedException ignored) {
        }
    }

    /** The viewer's side: a transport whose every connection is a fresh subchannel. */
    public static RelayTransport client(Dilation d) {
        return new LocalClientTransport("warren", "", () -> {
            try {
                return new SubchannelConn(d.open(SUBPROTOCOL));
            } catch (IOException e) {
                throw new UncheckedIOException("warren: cannot open a subchannel", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted");
            }
        });
    }

    @Override
    public void close() {
        closed = true;
        served.clear();
    }
}
