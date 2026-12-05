package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Credentials exist only while the vault is open; the old plain files are moved in and deleted. */
class SecretsTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("secrets-test").toString());
    }

    @AfterAll
    static void restore() {
        Secrets.detach();
        System.setProperty("user.home", home);
    }

    @Test
    void legacyFilesMoveInAndLockingHidesThem() throws IOException {
        Files.writeString(Home.file("account.json"), "{\"url\":\"http://x\",\"token\":\"t0k\",\"email\":\"a@example.com\"}");
        Files.writeString(Home.file("drive.json"), "{\"refreshToken\":\"r1\"}");
        Secrets.detach();
        assertTrue(AccountStore.load().isEmpty(), "locked: no sign-in, and the file is not read");
        var v = Vault.create("long enough pass".toCharArray());
        Secrets.attach(v);
        assertFalse(Files.exists(Home.file("account.json")));
        assertFalse(Files.exists(Home.file("drive.json")));
        assertEquals("a@example.com", AccountStore.load().orElseThrow().email());
        assertEquals("r1", Secrets.get("drive").orElseThrow().get("refreshToken"));
        assertFalse(Files.readString(Vault.path()).contains("t0k"));
        var before = AccountStore.stamp();
        AccountStore.delete();
        assertNotEquals(before, AccountStore.stamp());
        assertTrue(AccountStore.load().isEmpty());
        Secrets.detach();
        Secrets.attach(Vault.open("long enough pass".toCharArray()));
        assertEquals("r1", Secrets.get("drive").orElseThrow().get("refreshToken"), "kept across opens");
    }
}
