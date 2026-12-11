package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The test mark in the file header (PRP 001C) and what an earlier cfucli does with such a file. An earlier cfucli ignores
 *  header keys it does not know and seals and opens with the fixed associated data "cfucli-vault-v1" only, which is what
 *  {@code Vault.cipher(.., false)} does here: it must refuse a marked file (tag failure) and still open an unmarked one. */
class VaultMarkFormatTest {

    String home;

    @BeforeEach
    void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("vault-mark-test").toString());
    }

    @AfterEach
    void restore() {
        System.setProperty("user.home", home);
    }

    static byte[] sealed(Vault v) throws Exception {
        return Base64.getDecoder().decode(VaultFile.read().path("data").asText());
    }

    @Test
    void anEarlierCfucliRefusesAMarkedFileAndOpensAnUnmarkedOne() throws Exception {
        var plain = Vault.create("correct horse battery".toCharArray());
        var nonce = Base64.getDecoder().decode(VaultFile.nonce(VaultFile.read()));
        assertDoesNotThrow(() -> Vault.cipher(javax.crypto.Cipher.DECRYPT_MODE, plain.key, nonce, false).doFinal(sealed(plain)), "unmarked: the old reading works");
        plain.markTest();
        assertTrue(Vault.headerTest());
        var nonce2 = Base64.getDecoder().decode(VaultFile.nonce(VaultFile.read()));
        assertThrows(javax.crypto.AEADBadTagException.class, () -> Vault.cipher(javax.crypto.Cipher.DECRYPT_MODE, plain.key, nonce2, false).doFinal(sealed(plain)),
                "marked: the old reading fails the tag, so an earlier cfucli refuses (its wrong-passphrase message)");
        assertDoesNotThrow(() -> Vault.cipher(javax.crypto.Cipher.DECRYPT_MODE, plain.key, nonce2, true).doFinal(sealed(plain)));
    }

    @Test
    void theMarkIsKeptByEveryLaterWrite() {
        var v = Vault.create("correct horse battery".toCharArray());
        v.markTest();
        v.change(d -> d.withSecret("x", Map.of("a", "b")));
        assertTrue(Vault.headerTest());
        var again = Vault.open("correct horse battery".toCharArray());
        assertTrue(again.isTest());
        var moved = again.changePassphrase("correct horse battery".toCharArray(), "another long phrase".toCharArray());
        assertTrue(moved.isTest());
        assertTrue(Vault.headerTest());
        assertTrue(Vault.open("another long phrase".toCharArray()).isTest());
    }
}
