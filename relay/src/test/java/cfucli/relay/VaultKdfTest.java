package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The vault key from Bouncy Castle's Argon2id is byte for byte what password4j made, so every vault made
 *  since 2026-12-05 still opens. The two vectors were made with password4j 1.8.4 at the vault's own
 *  parameters (64 MiB, 3 passes, 1 lane) and stay valid if password4j ever leaves the tests. */
class VaultKdfTest {

    static final byte[] SALT = new byte[16];
    static {
        for (var i = 0; i < 16; i++) SALT[i] = (byte) i;
    }

    @Test
    void sameKeyAsBeforeAtTheVaultParameters() {
        assertEquals("e3c889ca40ed01e6b6771fc8a5bf16e35ad60b41c9bd5d7e6d63adf51e50b0fd",
                HexFormat.of().formatHex(VaultKdf.ARGON2ID.derive("correct horse".toCharArray(), SALT)));
        assertEquals("ecced6e1c1bd0a84371b8db5705404f8de95f1c7ba2a31a361f5c7c471811854",
                HexFormat.of().formatHex(VaultKdf.ARGON2ID.derive("pässwörd ж न".toCharArray(), SALT)));
    }

    @Test
    void sameKeyAsPassword4jForOtherParameters() {
        var random = new SecureRandom();
        for (var memory : List.of(8, 64, 1024)) {
            for (var passes : List.of(1, 3)) {
                for (var lanes : List.of(1, 2)) {
                    var salt = new byte[16];
                    random.nextBytes(salt);
                    var pass = "pass " + memory + passes + lanes;
                    var ours = new VaultKdf("Argon2id", 0, memory, passes, lanes).derive(pass.toCharArray(), salt);
                    var theirs = com.password4j.Argon2Function.getInstance(memory, passes, lanes, 32, com.password4j.types.Argon2.ID)
                            .hash(pass.getBytes(StandardCharsets.UTF_8), salt).getBytes();
                    assertArrayEquals(theirs, ours, "m=" + memory + " t=" + passes + " p=" + lanes);
                }
            }
        }
    }
}
