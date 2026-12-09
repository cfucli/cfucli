package cfucli.node;

import module java.base;
import cfucli.relay.Home;

/** What has been taken back across the nodes of this home: an epoch that a clear replaces with a fresh random one (every
 *  lease sealed under the old epoch ends, in every node), and the leases withdrawn one by one. Sealed like the leases
 *  themselves (SharedLeases), so only a holder of the open vault can write it.
 *  <p>
 *  It fails closed (orchestrator review, 2026-12-09). A missing file or one that does not verify means NO shared lease
 *  counts: deleting it must not undo a withdrawal or a clear. The next node that writes a lease starts a new state with
 *  a fresh random epoch, so nothing sealed before the deletion ever matches again. A version counter, raised by every
 *  write, is remembered in memory per process at its highest; a lower one (an older sealed copy put back) is treated as
 *  invalid. A process started after such a copy was put back cannot tell, which is the same limit as putting back an
 *  older copy of the vault file itself. */
final class SharedLeaseState {

    static final SecureRandom RANDOM = new SecureRandom();
    /** The highest version this process has seen, per state file (one per home). */
    static final Map<Path, Long> HIGHEST = new ConcurrentHashMap<>();

    long epoch, version;
    final TreeSet<String> revoked = new TreeSet<>();

    static Path file() {
        return Home.subdir("run").resolve("lease-state.json");
    }

    /** The sealed state, or empty: missing, does not verify, or older than one already seen here. */
    static Optional<SharedLeaseState> read(byte[] key) {
        try {
            var n = Wire.JSON.readTree(Files.readString(file()));
            var s = new SharedLeaseState();
            s.epoch = n.path("epoch").asLong();
            s.version = n.path("version").asLong(-1);
            n.path("revoked").forEach(i -> s.revoked.add(i.asText()));
            if (!MessageDigest.isEqual(s.mac(key).getBytes(StandardCharsets.US_ASCII), n.path("mac").asText("").getBytes(StandardCharsets.US_ASCII)))
                return Optional.empty();
            if (s.version < HIGHEST.getOrDefault(file(), 0L)) return Optional.empty();
            HIGHEST.merge(file(), s.version, Math::max);
            return Optional.of(s);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The valid state, or a new one with a fresh random epoch, written now, for a node about to seal a lease. */
    static SharedLeaseState current(byte[] key) {
        return locked(() -> read(key).orElseGet(() -> {
            var s = new SharedLeaseState();
            s.epoch = freshEpoch();
            s.write(key);
            return s;
        }));
    }

    /** Withdraws one lease wherever it was given. */
    static void revoke(byte[] key, String id) {
        locked(() -> {
            var s = current(key);
            s.revoked.add(id);
            s.write(key);
            return s;
        });
    }

    /** Ends every lease given so far in this home: a new random epoch. */
    static void clear(byte[] key) {
        locked(() -> {
            var s = current(key);
            s.epoch = freshEpoch();
            s.revoked.clear();
            s.write(key);
            return s;
        });
    }

    /** Ends every lease of this home without the vault's key (Exit, audit M8): with no state no shared lease counts, a
     *  node that had seen one ends its own at its next check, and the next lease sealed starts a fresh random epoch. */
    static void drop() {
        locked(() -> {
            try {
                Files.deleteIfExists(file());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
    }

    static long freshEpoch() {
        return RANDOM.nextLong() & Long.MAX_VALUE;
    }

    void write(byte[] key) {
        version = Math.max(version, HIGHEST.getOrDefault(file(), 0L)) + 1;
        try {
            var n = Wire.obj().put("epoch", epoch).put("version", version);
            var ids = n.putArray("revoked");
            revoked.forEach(ids::add);
            n.put("mac", mac(key));
            var tmp = file().resolveSibling("lease-state.json.tmp");
            Files.writeString(tmp, Wire.JSON.writeValueAsString(n));
            Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            HIGHEST.merge(file(), version, Math::max);
        } catch (IOException e) {
            System.err.println("[node] could not record a lease taken back: " + e.getMessage());
        }
    }

    String mac(byte[] key) {
        return SharedLeases.mac(key, "state\n" + epoch + "\n" + version + "\n" + String.join(",", revoked));
    }

    /** One writer at a time across the nodes of this home, so two changes do not overwrite each other's version. */
    static SharedLeaseState locked(Supplier<SharedLeaseState> change) {
        LOCK.lock();
        try {
            if (LOCK.getHoldCount() > 1) return change.get();
            try (var ch = FileChannel.open(Home.subdir("run").resolve("lease-state.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 var ignored = ch.lock()) {
                return change.get();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        } finally {
            LOCK.unlock();
        }
    }

    /** The nodes inside one process (the window's own) share the file lock, which Java grants once per process. */
    static final java.util.concurrent.locks.ReentrantLock LOCK = new java.util.concurrent.locks.ReentrantLock();
}
