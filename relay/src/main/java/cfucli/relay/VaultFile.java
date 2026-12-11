package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

import static java.nio.file.StandardOpenOption.*;

/** The vault on disk, shared by every cfucli process of this user (a node, a window's own node, the
 *  cli): each write re-reads the file under a lock that spans processes and changes what is on disk,
 *  so one process never writes back a stale copy over another's change (PRP 000W, item 43). */
final class VaultFile {

    static final Object MONITOR = new Object();

    static Path lockPath() {
        return Home.file(Vault.FILE + ".lock");
    }

    /** One at a time across processes (an OS file lock) and inside this one (the monitor, since a JVM
     *  refuses a second lock on a file it already locks). */
    static <T> T locked(Callable<T> body) {
        synchronized (MONITOR) {
            try (var ch = FileChannel.open(lockPath(), CREATE, WRITE); var l = ch.lock()) {
                return body.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (NoSuchFileException e) {
                throw new IllegalStateException("the vault is gone (reset by another cfucli on this machine?): unlock this one again");
            } catch (Exception e) {
                throw new IllegalStateException("cannot write " + Vault.path() + ": " + e.getMessage(), e);
            }
        }
    }

    static JsonNode read() throws IOException {
        return Vault.JSON.readTree(Files.readString(Vault.path(), StandardCharsets.UTF_8));
    }

    static byte[] salt(JsonNode n) {
        return Base64.getDecoder().decode(n.path("salt").asText());
    }

    static boolean test(JsonNode n) {
        return n.path("test").asBoolean(false);
    }

    static String nonce(JsonNode n) {
        return n.path("nonce").asText();
    }

    static VaultData decrypt(JsonNode n, byte[] key) throws IOException, GeneralSecurityException {
        var dec = Base64.getDecoder();
        var plain = Vault.cipher(Cipher.DECRYPT_MODE, key, dec.decode(nonce(n)), test(n)).doFinal(dec.decode(n.path("data").asText()));
        return Vault.JSON.readValue(plain, VaultData.class);
    }

    /** Writes the whole file (a temporary file moved over it) and returns the nonce it was sealed with. */
    static String write(byte[] key, byte[] salt, VaultKdf kdf, VaultData data, boolean test) throws IOException, GeneralSecurityException {
        var nonce = Vault.random(Vault.NONCE);
        var enc = Base64.getEncoder();
        var n = Vault.JSON.createObjectNode().put("v", 1).put("kdf", kdf.name());
        if (kdf.argon()) n.put("memoryKiB", kdf.memoryKiB()).put("passes", kdf.passes()).put("lanes", kdf.lanes());
        else n.put("rounds", kdf.rounds());
        if (test) n.put("test", true);
        n.put("salt", enc.encodeToString(salt)).put("nonce", enc.encodeToString(nonce))
                .put("data", enc.encodeToString(Vault.cipher(Cipher.ENCRYPT_MODE, key, nonce, test).doFinal(Vault.JSON.writeValueAsBytes(data))));
        var tmp = Vault.path().resolveSibling(Vault.FILE + ".tmp");
        Files.writeString(tmp, n.toPrettyString(), StandardCharsets.UTF_8);
        replace(tmp, Vault.path());
        return enc.encodeToString(nonce);
    }

    /** Windows refuses to replace a file another process has open at that instant (one reading it
     *  for {@link Vault#data}); that lasts microseconds, so a few tries cover it. */
    static void replace(Path tmp, Path target) throws IOException {
        for (var i = 0; ; i++) {
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (AccessDeniedException e) {
                if (i == 40) throw e;
                LockSupport.parkNanos(25_000_000);
            }
        }
    }

    private VaultFile() {}
}
