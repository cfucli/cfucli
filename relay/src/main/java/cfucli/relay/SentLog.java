package cfucli.relay;

import module java.base;

/** The frames this end sent lately, exactly as they went on the wire, so a far end that finds a
 *  gap can have them again. Kept to about {@link #MAX_BYTES}; the oldest go first. */
final class SentLog {

    static final long MAX_BYTES = 8L << 20;

    final NavigableMap<Long, byte[]> wire = new TreeMap<>();
    long bytes;

    synchronized void add(long seq, byte[] w) {
        wire.put(seq, w);
        bytes += w.length;
        while (bytes > MAX_BYTES && wire.size() > 1) bytes -= wire.pollFirstEntry().getValue().length;
    }

    synchronized List<byte[]> range(long from, long to) {
        return List.copyOf(wire.subMap(from, true, to, true).values());
    }
}
