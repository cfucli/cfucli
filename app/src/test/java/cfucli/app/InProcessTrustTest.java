package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.Settings;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Security review of phases 1-2, M1 and M2: the app is not trusted from birth. Until a passphrase typed in the app is
 *  accepted, InProcessNode runs only OPEN verbs, as the pipe did for a window that had not proved it; {@code leases clear}
 *  ends the trust again. */
class InProcessTrustTest {

    static final String PASS = "correct horse";
    static String home;
    NodeService service;
    InProcessNode window;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("inproc-trust").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @BeforeEach
    void fresh() {
        service = new NodeService("trust" + (System.nanoTime() % 100000), new Settings().lanDirect(false));
        window = new InProcessNode(service);
        // the vault was made and opened by someone else (a cli unlock), not by a passphrase typed in this app
        service.dispatch("unlock", Wire.request("unlock", Map.of("passphrase", PASS, "create", !cfucli.relay.Vault.exists())).get("args"));
    }

    @AfterEach
    void close() {
        service.close();
    }

    @Test
    void notTrustedFromBirth() {
        assertFalse(service.ownProcessTrusted());
        var e = assertThrows(NodeException.class, () -> window.call("sessions", Map.of()));
        assertEquals("passphrase", e.code);
        assertThrows(NodeException.class, () -> window.call("record", Map.of("action", "start", "side", "local")), "FULL verb");
        assertDoesNotThrow(() -> window.call("ping", Map.of()), "OPEN verbs run");
    }

    /** Review N2: a verb that ignores the passphrase it was handed does not let the app in. */
    @Test
    void aJunkPassphraseOnAVerbThatIgnoresItProvesNothing() {
        window.call("approvals", Map.of("do", "list", "passphrase", "junk"));
        assertFalse(service.ownProcessTrusted());
        window.call("approvals", Map.of("do", "list", "passphrase", PASS));
        assertTrue(service.ownProcessTrusted(), "the right one, verified by the vault, does");
    }

    @Test
    void vaultStatusSaysTheWindowIsNotLetInSoTheUnlockPathShows() {
        assertFalse(window.call("vault", Map.of("do", "status")).path("trusted").asBoolean(true));
    }

    @Test
    void aWrongPassphraseProvesNothingARightOneLetsTheAppIn() {
        assertThrows(RuntimeException.class, () -> window.call("unlock", Map.of("passphrase", "wrong", "create", false)));
        assertFalse(service.ownProcessTrusted());
        assertThrows(NodeException.class, () -> window.call("sessions", Map.of()));
        window.call("unlock", Map.of("passphrase", PASS, "create", false));
        assertTrue(service.ownProcessTrusted());
        assertTrue(window.call("vault", Map.of("do", "status")).path("trusted").asBoolean(false));
        assertDoesNotThrow(() -> window.call("sessions", Map.of()));
    }

    /** M2: {@code leases clear} drops the window trust; the app is let in again by the next accepted passphrase. */
    @Test
    void leasesClearEndsTheTrustAndTheNextPassphraseRestoresIt() {
        window.call("unlock", Map.of("passphrase", PASS, "create", false));
        assertTrue(service.ownProcessTrusted());
        service.gate().revokeAll();
        assertFalse(service.ownProcessTrusted(), "cleared");
        assertThrows(NodeException.class, () -> window.call("sessions", Map.of()));
        window.call("unlock", Map.of("passphrase", PASS, "create", false));
        assertTrue(service.ownProcessTrusted(), "let in again by the passphrase");
    }
}
