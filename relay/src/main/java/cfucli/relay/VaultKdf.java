package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** How the vault's key is made from the passphrase; written into the file so a vault always opens:
 *  Argon2id (64 MiB, 3 passes) since 2026-12-05, PBKDF2-HMAC-SHA256 (600 000 rounds) before. */
record VaultKdf(String name, int rounds, int memoryKiB, int passes, int lanes) {

    static final int ROUNDS = 600_000;
    static final VaultKdf
            ARGON2ID = new VaultKdf("Argon2id", 0, 65_536, 3, 1),
            PBKDF2 = new VaultKdf("PBKDF2WithHmacSHA256", ROUNDS, 0, 0, 0);

    /** Upper bounds on what a vault file may ask of unlock (audit I2): cfucli writes 64 MiB, 3 passes, 1 lane and
     *  600 000 rounds; a crafted file asking for more would only make unlock allocate or spin, since a vault is
     *  sealed under the key its own settings made. Lower settings are not refused: they only lock the user out. */
    static final int MAX_MEMORY_KIB = 262_144, MAX_PASSES = 10, MAX_LANES = 8, MAX_ROUNDS = 5_000_000;

    static VaultKdf read(JsonNode n) {
        if ("Argon2id".equals(n.path("kdf").asText())) {
            var k = new VaultKdf("Argon2id", 0, n.path("memoryKiB").asInt(65_536), n.path("passes").asInt(3), n.path("lanes").asInt(1));
            if (k.lanes < 1 || k.lanes > MAX_LANES || k.passes < 1 || k.passes > MAX_PASSES || k.memoryKiB < 8 * k.lanes || k.memoryKiB > MAX_MEMORY_KIB)
                throw new IllegalStateException("this vault file asks for key settings cfucli never writes: refusing to unlock it");
            return k;
        }
        var rounds = n.path("rounds").asInt(ROUNDS);
        if (rounds < 1 || rounds > MAX_ROUNDS) throw new IllegalStateException("this vault file asks for key settings cfucli never writes: refusing to unlock it");
        return new VaultKdf("PBKDF2WithHmacSHA256", rounds, 0, 0, 0);
    }

    boolean argon() {
        return name.equals("Argon2id");
    }

    /** After Argon2id, one full collection: its 64 MiB of blocks fill the young generation while they are allocated, so
     *  they are promoted, and Serial grows the old generation rather than collect it; uncollected, every passphrase
     *  check added about 70 MB to a busy node (PRP 0016). Measured: 70-110 ms after a hash of 0.9-1.4 s, the heap
     *  back at 19-27 MB committed each time. */
    byte[] derive(char[] passphrase, byte[] salt) {
        if (!argon()) return pbkdf2(passphrase, salt);
        var key = argon2id(passphrase, salt);
        System.gc();
        return key;
    }

    /** A fresh generator each time, which zeroes its 64 MiB when done and is then garbage. password4j, used before,
     *  kept every instance in a static map with a 64 MiB matrix for the life of the process, and left each hash's
     *  working copy unzeroed (PRP 0016, 00160C-node-memory.md). Same RFC 9106 Argon2id v1.3, same bytes. */
    byte[] argon2id(char[] passphrase, byte[] salt) {
        var bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(passphrase));
        var plain = new byte[bytes.remaining()];
        bytes.get(plain);
        if (bytes.hasArray()) Arrays.fill(bytes.array(), (byte) 0);
        try {
            var gen = new Argon2BytesGenerator();
            gen.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withMemoryAsKB(memoryKiB).withIterations(passes).withParallelism(lanes).withSalt(salt).build());
            var key = new byte[32];
            gen.generateBytes(plain, key);
            return key;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    byte[] pbkdf2(char[] passphrase, byte[] salt) {
        try {
            var spec = new PBEKeySpec(passphrase, salt, rounds, 256);
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
