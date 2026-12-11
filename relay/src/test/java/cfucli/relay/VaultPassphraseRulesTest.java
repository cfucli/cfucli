package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit M7 and I2 (PRP 0016, 2026-12-11): a new passphrase has at least ten characters, an older and
 *  shorter one keeps opening, and the key settings in the vault file are bounded so a crafted file
 *  cannot make unlock allocate gigabytes. Scratch home. */
class VaultPassphraseRulesTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("vault-rules-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void newPassphraseNeedsTenCharacters() {
        assertThrows(IllegalArgumentException.class, () -> Vault.checkNew("mango7".toCharArray()));
        assertThrows(IllegalArgumentException.class, () -> Vault.checkNew("mango tre".toCharArray()), "nine");
        Vault.checkNew("mango tree 7".toCharArray());
        Vault.checkNew("mango tree".toCharArray());
    }

    @Test
    void kdfSettingsFromTheFileAreBounded() throws IOException {
        var m = new ObjectMapper();
        assertDoesNotThrow(() -> VaultKdf.read(m.readTree("{\"kdf\":\"Argon2id\",\"memoryKiB\":65536,\"passes\":3,\"lanes\":1}")));
        assertDoesNotThrow(() -> VaultKdf.read(m.readTree("{\"kdf\":\"PBKDF2WithHmacSHA256\",\"rounds\":600000}")));
        assertThrows(IllegalStateException.class, () -> VaultKdf.read(m.readTree("{\"kdf\":\"Argon2id\",\"memoryKiB\":8000000,\"passes\":3,\"lanes\":1}")));
        assertThrows(IllegalStateException.class, () -> VaultKdf.read(m.readTree("{\"kdf\":\"Argon2id\",\"memoryKiB\":65536,\"passes\":100000,\"lanes\":1}")));
        assertThrows(IllegalStateException.class, () -> VaultKdf.read(m.readTree("{\"kdf\":\"Argon2id\",\"memoryKiB\":65536,\"passes\":3,\"lanes\":64}")));
        assertThrows(IllegalStateException.class, () -> VaultKdf.read(m.readTree("{\"kdf\":\"PBKDF2WithHmacSHA256\",\"rounds\":2000000000}")));
        assertThrows(IllegalStateException.class, () -> VaultKdf.read(m.readTree("{\"kdf\":\"Argon2id\",\"memoryKiB\":-5,\"passes\":3,\"lanes\":1}")));
    }
}
