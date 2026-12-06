package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** How the vault's key is made from the passphrase; written into the file so a vault always opens:
 *  Argon2id (64 MiB, 3 passes) since 2026-12-05, PBKDF2-HMAC-SHA256 (600 000 rounds) before. */
record VaultKdf(String name, int rounds, int memoryKiB, int passes, int lanes) {

    static final int ROUNDS = 600_000;
    static final VaultKdf
            ARGON2ID = new VaultKdf("Argon2id", 0, 65_536, 3, 1),
            PBKDF2 = new VaultKdf("PBKDF2WithHmacSHA256", ROUNDS, 0, 0, 0);

    static VaultKdf read(JsonNode n) {
        if ("Argon2id".equals(n.path("kdf").asText()))
            return new VaultKdf("Argon2id", 0, n.path("memoryKiB").asInt(65_536), n.path("passes").asInt(3), n.path("lanes").asInt(1));
        return new VaultKdf("PBKDF2WithHmacSHA256", n.path("rounds").asInt(ROUNDS), 0, 0, 0);
    }

    boolean argon() {
        return name.equals("Argon2id");
    }

    byte[] derive(char[] passphrase, byte[] salt) {
        return argon() ? argon2id(passphrase, salt) : pbkdf2(passphrase, salt);
    }

    byte[] argon2id(char[] passphrase, byte[] salt) {
        var bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(passphrase));
        var plain = new byte[bytes.remaining()];
        bytes.get(plain);
        try {
            return com.password4j.Argon2Function.getInstance(memoryKiB, passes, lanes, 32, com.password4j.types.Argon2.ID)
                    .hash(plain, salt).getBytes();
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
