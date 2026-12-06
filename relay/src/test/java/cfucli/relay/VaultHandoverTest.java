package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** A vault opened with the key another process holds it open with; a wrong key opens nothing; a
 *  holder whose key is stale (the passphrase changed elsewhere) cannot write the vault back under
 *  the old passphrase. Runs in a scratch home. */
class VaultHandoverTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("handover-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void handOverWrongKeyAndStaleHolder() {
        var first = Vault.create("correct horse".toCharArray());
        var second = Vault.openWithKey(first.handoverKey());
        assertEquals(first.machineKey().publicKeyText(), second.machineKey().publicKeyText());
        second.update(second.data());
        var wrong = first.handoverKey();
        wrong[0] ^= 1;
        assertThrows(SecurityException.class, () -> Vault.openWithKey(wrong));
        first.changePassphrase("correct horse".toCharArray(), "new staple".toCharArray());
        var e = assertThrows(IllegalStateException.class, () -> second.update(second.data()));
        assertTrue(e.getMessage().contains("changed by another cfucli"), e.getMessage());
        assertEquals(first.machineKey().publicKeyText(), Vault.open("new staple".toCharArray()).machineKey().publicKeyText());
    }
}
