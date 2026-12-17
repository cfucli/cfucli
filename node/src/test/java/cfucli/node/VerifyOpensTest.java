package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001J: {@code vault verify} is what an approval window asks when a person types the passphrase into it. On a node
 *  whose vault is still locked the right passphrase opens it, as it does when a terminal proves it to the gate; it was
 *  refused as "locked", which the window could only show as a wrong passphrase. */
class VerifyOpensTest {

    static final String PASS = "verify opens phrase";
    static String home;
    NodeService node;

    @BeforeEach
    void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("verify-test").toString());
    }

    @AfterEach
    void restore() {
        if (node != null) node.close();
        System.setProperty("user.home", home);
    }

    NodeService lockedNode() {
        Vault.create(PASS.toCharArray());
        node = new NodeService("verify", new Settings().lanDirect(false));
        assertFalse(unlocked());
        return node;
    }

    boolean unlocked() {
        return node.dispatch("vault", Wire.obj()).path("unlocked").asBoolean();
    }

    void verify(String passphrase) {
        node.dispatch("vault", Wire.obj().put("do", "verify").put("passphrase", passphrase));
    }

    @Test
    void theRightPassphraseOpensALockedNode() {
        lockedNode();
        verify(PASS);
        assertTrue(unlocked());
        assertDoesNotThrow(() -> node.dispatch("contact", Wire.obj()), "what the approved call needs is open");
        assertDoesNotThrow(() -> verify(PASS), "and it is still checked once open");
        assertThrows(SecurityException.class, () -> verify("another phrase"));
    }

    @Test
    void aWrongOneLeavesItLocked() {
        lockedNode();
        assertThrows(SecurityException.class, () -> verify("another phrase"));
        assertFalse(unlocked());
    }

    @Test
    void withNoVaultLeftItSaysSoAndMakesNone() throws IOException {
        lockedNode();
        Files.delete(Vault.path());
        var e = assertThrows(IllegalStateException.class, () -> verify(PASS));
        assertEquals(NodeVault.GONE, e.getMessage());
        assertFalse(Vault.exists());
    }
}
