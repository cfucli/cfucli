package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The vault opens with its passphrase only, keeps the machine key across opens, and its file shows
 *  nothing of the key. Runs in a scratch home. */
class VaultTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("vault-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void createOpenWrongReset() throws IOException {
        var v = Vault.create("correct horse".toCharArray());
        var pub = v.machineKey().publicKeyText();
        assertThrows(IllegalStateException.class, () -> Vault.create("another one".toCharArray()));
        assertThrows(SecurityException.class, () -> Vault.open("wrong horse".toCharArray()));
        var again = Vault.open("correct horse".toCharArray());
        assertEquals(pub, again.machineKey().publicKeyText());
        assertFalse(Files.readString(Vault.path()).contains(v.data().privateKey()), "the file holds no key in the clear");
        var a = v.machineKey().keyPair(); var b = MachineKey.of(VaultData.fresh()).keyPair();
        assertArrayEquals(KeyExchange.agree(a.getPrivate(), b.getPublic()), KeyExchange.agree(b.getPrivate(), a.getPublic()));
        assertEquals(24, again.machineKey().fingerprint().length());
        assertThrows(SecurityException.class, () -> again.require("wrong horse".toCharArray()));
        again.require("correct horse".toCharArray());
        assertThrows(SecurityException.class, () -> again.changePassphrase("wrong horse".toCharArray(), "new staple".toCharArray()));
        again.changePassphrase("correct horse".toCharArray(), "new staple".toCharArray());
        assertThrows(SecurityException.class, () -> Vault.open("correct horse".toCharArray()));
        assertEquals(pub, Vault.open("new staple".toCharArray()).machineKey().publicKeyText());
        var aside = Vault.reset();
        assertTrue(Files.exists(aside));
        assertFalse(Vault.exists());
    }
}
