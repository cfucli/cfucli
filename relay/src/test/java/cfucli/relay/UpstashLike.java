package cfucli.relay;

import module java.base;

/** An in-memory relay that fails the way Upstash does, so its fixes are proved without the live
 *  database: a read whose reply would pass {@code maxReplyBytes} is refused whole with Upstash's
 *  own error, keys carry TTLs ({@code -1} none, {@code -2} absent), trims and deletes are recorded. */
final class UpstashLike implements RelayTransport {

    final LocalTransport store = new LocalTransport(new LocalStore(), false, "upstash-like");
    final Map<String, Long> ttls = new ConcurrentHashMap<>();
    final List<String> trims = new CopyOnWriteArrayList<>(), deleted = new CopyOnWriteArrayList<>();
    final AtomicInteger refused = new AtomicInteger();
    final long maxReplyBytes;

    UpstashLike(long maxReplyBytes) {
        this.maxReplyBytes = maxReplyBytes;
    }

    @Override public String name() { return "upstash-like"; }
    @Override public Duration pollInterval() { return Duration.ofMillis(50); }

    @Override
    public String append(String stream, byte[] payload, long maxLen) {
        ttls.putIfAbsent(stream, -1L);
        return store.append(stream, payload, maxLen);
    }

    @Override
    public List<StreamRecord> read(String stream, String fromId, int count, Duration block) {
        var all = store.read(stream, fromId, count, block);
        var bytes = all.stream().mapToLong(r -> r.payload().length).sum();
        if (bytes > maxReplyBytes) {
            refused.incrementAndGet();
            throw new IllegalStateException("ERR max request size exceeded. Limit: " + maxReplyBytes + " bytes");
        }
        return all;
    }

    @Override public String lastId(String stream) { return store.lastId(stream); }

    @Override
    public void putMeta(String key, Map<String, String> fields, Duration ttl) {
        store.putMeta(key, fields, ttl);
        ttls.put(key, ttl == null ? -1L : ttl.toSeconds());
    }

    @Override public Map<String, String> getMeta(String key) { return store.getMeta(key); }

    @Override
    public void touch(String key, Duration ttl) {
        if (ttls.containsKey(key)) ttls.put(key, ttl.toSeconds());
    }

    @Override
    public void delete(String... keys) {
        for (var k : keys) {
            deleted.add(k);
            ttls.remove(k);
        }
        store.delete(keys);
    }

    @Override public void trim(String stream, String minId) { trims.add(stream + " " + minId); }
    @Override public List<String> keys(String pattern) {
        var prefix = pattern.replace("*", "");
        return ttls.keySet().stream().filter(k -> k.startsWith(prefix)).toList();
    }
    @Override public long ttl(String key) { return ttls.getOrDefault(key, -2L); }
    @Override public void ping() {}
    @Override public void close() {}
}
