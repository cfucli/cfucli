package cfucli.node;

import module java.base;
import cfucli.relay.*;

/** A relay for in-process probes: a local store that says it is not direct, so a session treats it
 *  as the Worker or Upstash (warren is offered over it, the host polls it at the relay's pace). */
final class StandInRelay implements RelayTransport {

    final LocalTransport store = new LocalTransport(new LocalStore(), false, "relay");
    volatile boolean down;

    @Override public String name() { return "relay"; }
    @Override public boolean direct() { return false; }
    @Override public Duration pollInterval() { return Duration.ofMillis(300); }

    RelayTransport up() {
        if (down) throw new IllegalStateException("stand-in relay is down");
        return store;
    }

    @Override public String append(String stream, byte[] payload, long maxLen) { return up().append(stream, payload, maxLen); }
    @Override public List<StreamRecord> read(String stream, String fromId, int count, Duration block) { return up().read(stream, fromId, count, block); }
    @Override public String lastId(String stream) { return up().lastId(stream); }
    @Override public void putMeta(String key, Map<String, String> fields, Duration ttl) { up().putMeta(key, fields, ttl); }
    @Override public Map<String, String> getMeta(String key) { return up().getMeta(key); }
    @Override public void touch(String key, Duration ttl) { up().touch(key, ttl); }
    @Override public void delete(String... keys) { up().delete(keys); }
    @Override public void ping() { up().ping(); }
    @Override public void close() {}
}
