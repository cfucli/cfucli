package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** D15: status names the signed-in account to the local caller whenever the node has the vault open (the sign-in is
 *  kept in the vault); a locked node says it is locked, so a script knows to unlock rather than think it is signed out. */
class StatusAccountTest {

    static final String PASS = "throwaway-status-1";
    static String home;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("status-test").toString());
        ScratchHome.require();
    }

    @AfterAll
    static void stop() {
        RecordDb.shutdown();
        System.setProperty("user.home", home);
    }

    @Test
    void aLockedNodeSaysSoAndAnOpenOneNamesTheAccount() {
        Vault.create(PASS.toCharArray());
        var service = new NodeService("st", new Settings().lanDirect(false).warren(false));
        try {
            var locked = service.dispatch("status", Wire.obj());
            assertFalse(locked.path("vaultOpen").asBoolean(true));
            assertFalse(locked.has("signedInAs"));
            service.vault.unlock(Wire.obj().put("passphrase", PASS));
            AccountStore.save(new Account().url("http://127.0.0.1:9").token("t0ken-for-a-test").email("test-a@example.org"));
            var open = service.dispatch("status", Wire.obj());
            assertTrue(open.path("vaultOpen").asBoolean(false));
            assertEquals("test-a@example.org", open.path("signedInAs").asText());
        } finally {
            service.close();
        }
    }
}
