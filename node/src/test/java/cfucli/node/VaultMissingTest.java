package cfucli.node;

import module java.base;
import cfucli.relay.Home;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.ProcessTree;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit C1: the gate decides "no vault yet" from what the node holds, never from the file alone. A node that held the
 *  vault stays closed when the file disappears; a node started with no file stays closed when a former vault left a
 *  trace; only a home where no vault was ever made lets every caller in. Each test has a home of its own. */
class VaultMissingTest {

    static final String PASS = "missing file phrase";
    static String home;

    final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());

    @BeforeAll
    static void keep() {
        home = System.getProperty("user.home");
    }

    @BeforeEach
    void scratch() throws IOException {
        System.setProperty("user.home", Files.createTempDirectory("c1-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static NodeService node(String name) {
        return new NodeService(name, new Settings().lanDirect(false));
    }

    String admit(NodeService n, String verb, Map<String, Object> args) {
        var v = n.gate.admit(me, () -> ProcessTree.rawChain(me.pid()), verb, Wire.request(verb, args).get("args"), null, () -> {});
        return v instanceof Verdict.Refuse r ? r.code() : "allowed";
    }

    static void unlock(NodeService n) {
        n.dispatch("unlock", Wire.request("unlock", Map.of("passphrase", PASS)).get("args"));
    }

    @Test
    void aNodeThatHeldTheVaultStaysClosedWhenTheFileIsRenamed() throws IOException {
        Vault.create(PASS.toCharArray());
        try (var n = node("c1a")) {
            unlock(n);
            assertNotEquals("allowed", admit(n, "connect", Map.of()));
            var away = Files.move(Vault.path(), Vault.path().resolveSibling("elsewhere.bin"));
            for (var verb : List.of("connect", "exec", "keys", "grep", "host", "record", "shutdown"))
                assertNotEquals("allowed", admit(n, verb, Map.of()), verb + " with the file renamed away");
            Files.delete(Home.file("vault.made"));
            assertNotEquals("allowed", admit(n, "exec", Map.of()), "no trace on disk at all: this node held it");
            Files.move(away, Vault.path());
            assertNotEquals("allowed", admit(n, "exec", Map.of()));
        }
    }

    @Test
    void aLockedNodeThatHeldTheVaultBeforeAResetStaysClosed() {
        Vault.create(PASS.toCharArray());
        try (var n = node("c1b")) {
            unlock(n);
            n.vault.drop();
            Vault.reset();
            assertEquals(Verdict.NO_VAULT, admit(n, "exec", Map.of()));
        }
    }

    @Test
    void aNodeStartedAfterAResetLetsInOnlyTheOpenVerbs() {
        Vault.create(PASS.toCharArray());
        Vault.reset();
        try (var n = node("c1c")) {
            assertEquals(Verdict.NO_VAULT, admit(n, "exec", Map.of()));
            assertEquals(Verdict.NO_VAULT, admit(n, "sessions", Map.of()));
            assertEquals("allowed", admit(n, "ping", Map.of()));
            assertEquals("allowed", admit(n, "vault", Map.of("do", "status")));
            assertEquals("allowed", admit(n, "unlock", Map.of("create", true)));
            assertEquals(Verdict.NO_VAULT, admit(n, "vault", Map.of("do", "forget", "confirm", "RESET")));
            n.dispatch("unlock", Wire.request("unlock", Map.of("passphrase", "a brand new phrase", "create", true)).get("args"));
            assertEquals(Verdict.PASSPHRASE, admit(n, "exec", Map.of()), "a new vault: the gate asks as usual");
        }
    }

    /** Re-audit 1 (AuditR1Test proof 1): a node locked since it started, every trace of the vault then moved out of the
     *  home. Whether a vault existed is decided when the node starts, so it stays closed. */
    @Test
    void aNodeLockedSinceItStartedStaysClosedWhenEveryTraceIsMovedOut() throws IOException {
        Vault.create(PASS.toCharArray());
        try (var n = node("c1g")) {
            assertNotEquals("allowed", admit(n, "keys", Map.of()));
            var aside = Files.createTempDirectory("aside");
            Files.move(Vault.path(), aside.resolve("vault.cfv"));
            Files.move(Home.file("vault.made"), aside.resolve("vault.made"));
            assertFalse(Vault.everMade(), "no trace left in the home");
            for (var verb : List.of("keys", "exec", "grep", "host", "record", "join"))
                assertEquals(Verdict.NO_VAULT, admit(n, verb, Map.of()), verb);
            assertEquals(VaultState.GONE, n.vault.state());
        }
    }

    @Test
    void theMarkOfAVaultOnceMadeIsATraceToo() throws IOException {
        Vault.create(PASS.toCharArray());
        Files.delete(Vault.path());
        assertTrue(Files.exists(Home.file("vault.made")));
        try (var n = node("c1d")) {
            assertEquals(Verdict.NO_VAULT, admit(n, "exec", Map.of()));
        }
    }

    @Test
    void aHomeWhereNoVaultWasEverMadeAnswersAsBeforeLeases() {
        try (var n = node("c1e")) {
            assertEquals("allowed", admit(n, "exec", Map.of()));
        }
    }

    @Test
    void aWindowIsNotToldItIsTrustedBecauseTheFileIsMissing() {
        Vault.create(PASS.toCharArray());
        Vault.reset();
        var s = NodeServer.start("c1f", node("c1f"));
        try {
            var r = new NodeClient("c1f").asWindow().call("vault", Map.of("do", "status"), Duration.ofSeconds(20));
            assertFalse(r.path("exists").asBoolean());
            assertFalse(r.path("trusted").asBoolean(true), r.toString());
        } finally {
            s.close();
        }
    }
}
