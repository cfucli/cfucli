package cfucli.node;

import module java.base;
import cfucli.relay.Home;

/** What has been taken back across the nodes of this home: an epoch that a clear moves on (every lease given before it
 *  ends, in every node), and the leases withdrawn one by one. Sealed like the leases themselves (SharedLeases), so only
 *  a holder of the open vault can change it; a file that does not verify counts as nothing taken back, and a lease is
 *  honoured only while it carries the current epoch. */
final class SharedLeaseState {

    long epoch;
    final TreeSet<String> revoked = new TreeSet<>();

    static Path file() {
        return Home.subdir("run").resolve("lease-state.json");
    }

    static SharedLeaseState read(byte[] key) {
        var s = new SharedLeaseState();
        try {
            var n = Wire.JSON.readTree(Files.readString(file()));
            s.epoch = n.path("epoch").asLong(0);
            n.path("revoked").forEach(i -> s.revoked.add(i.asText()));
            if (MessageDigest.isEqual(s.mac(key).getBytes(StandardCharsets.US_ASCII), n.path("mac").asText("").getBytes(StandardCharsets.US_ASCII)))
                return s;
        } catch (IOException | RuntimeException ignored) {
        }
        return new SharedLeaseState();
    }

    /** Withdraws one lease wherever it was given. */
    static void revoke(byte[] key, String id) {
        var s = read(key);
        s.revoked.add(id);
        s.write(key);
    }

    /** Ends every lease given so far in this home. */
    static void clear(byte[] key) {
        var s = read(key);
        s.epoch++;
        s.revoked.clear();
        s.write(key);
    }

    void write(byte[] key) {
        try {
            var n = Wire.obj().put("epoch", epoch);
            var ids = n.putArray("revoked");
            revoked.forEach(ids::add);
            n.put("mac", mac(key));
            var tmp = file().resolveSibling("lease-state.json.tmp");
            Files.writeString(tmp, Wire.JSON.writeValueAsString(n));
            Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            System.err.println("[node] could not record a lease taken back: " + e.getMessage());
        }
    }

    String mac(byte[] key) {
        return SharedLeases.mac(key, "state\n" + epoch + "\n" + String.join(",", revoked));
    }
}
