package cfucli.node;

import module java.base;
import cfucli.relay.Contacts;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 0018: the passphrase is forgotten. The reset needs the word RESET (any case) and no passphrase, only while no
 *  cfucli of this home holds the vault open; it moves the vault aside and the next unlock makes a new one with no
 *  contacts, no approvals and a different machine key. Each test has a home of its own. */
class ForgotPassphraseTest {

    static final String PASS = "old forgotten phrase";
    static String home;

    @BeforeAll
    static void keep() {
        home = System.getProperty("user.home");
    }

    @BeforeEach
    void scratch() throws IOException {
        System.setProperty("user.home", Files.createTempDirectory("forgot-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static com.fasterxml.jackson.databind.JsonNode forget(NodeService n, Object confirm) {
        return n.dispatch("vault", Wire.request("vault", Map.of("do", "forget", "confirm", confirm)).get("args"));
    }

    static NodeServer serve(String name) {
        return NodeServer.start(name, new NodeService(name, new Settings().lanDirect(false)));
    }

    @Test
    void forgottenPassphraseResetsTheVaultAndANewOneWorks() {
        var first = Vault.create("another phrase".toCharArray());
        var firstKey = first.machineKey().publicKeyText();
        Vault.reset();
        var v = Vault.create(PASS.toCharArray());
        v.change(d -> Contacts.add(d, "bob", firstKey, ""));
        var oldKey = v.machineKey().publicKeyText();
        assertEquals(1, v.data().contacts().size());

        var node = new NodeService("fg", new Settings().lanDirect(false));
        assertFalse(node.vault.status().path("unlocked").asBoolean());

        assertThrows(IllegalArgumentException.class, () -> forget(node, "yes"), "the word RESET is required");
        assertTrue(Vault.exists(), "nothing happened without the word");

        var r = forget(node, "Reset");
        assertTrue(r.path("reset").asBoolean(), "the word in any case: capitals need Shift");
        assertFalse(Vault.exists(), "no vault: the window shows the set-a-passphrase screen");
        assertTrue(Files.exists(Path.of(r.path("movedTo").asText())), "moved aside, not deleted");
        assertEquals(0, r.path("stoppedNodes").size(), "no other cfucli held it");
        assertFalse(node.vault.status().path("exists").asBoolean());

        var gone = assertThrows(IllegalStateException.class, () -> node.dispatch("unlock",
                Wire.request("unlock", Map.of("passphrase", PASS)).get("args")));
        assertTrue(gone.getMessage().contains("Choose a new passphrase"), "a box still asking the old one says why: " + gone.getMessage());

        node.dispatch("unlock", Wire.request("unlock", Map.of("passphrase", "brand new phrase", "create", true)).get("args"));
        assertTrue(node.vault.status().path("unlocked").asBoolean(), "the new passphrase works");
        assertEquals(0, node.vault.require().data().contacts().size(), "contacts are gone");
        assertNotEquals(oldKey, node.vault.require().machineKey().publicKeyText(), "a new machine key");
        assertEquals(0, node.vault.require().data().approvals().size(), "approvals are gone");
        var here = assertThrows(IllegalStateException.class, () -> forget(node, "RESET"), "unlocked: forgetting is not for this");
        assertTrue(here.getMessage().contains("Nothing was changed"), here.getMessage());
        assertTrue(Vault.exists());
    }

    @Test
    void refusedWhileAnotherCfucliHoldsTheVaultOpen() {
        Vault.create(PASS.toCharArray());
        var a = serve("fa");
        var b = serve("fb");
        try {
            new NodeClient("fa").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
            var e = assertThrows(IllegalStateException.class, VaultForget::fromThisProcess, "the window's F4 and the terminal's word");
            assertTrue(e.getMessage().contains("fa"), "names the cfucli that holds it: " + e.getMessage());
            assertTrue(Vault.exists(), "nothing changed");
            assertTrue(a.service.vault.status().path("unlocked").asBoolean());
        } finally {
            a.close();
            b.close();
        }
    }

    @Test
    void aResetStopsEveryCfucliThatStillHoldsTheOldVault() {
        Vault.create(PASS.toCharArray());
        var a = serve("fa");
        var c = serve("fc");
        var d = serve("fd");
        try {
            new NodeClient("fa").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
            new NodeClient("fc").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
            var r = new NodeClient("fa").asWindow().call("vault", Map.of("do", "reset", "passphrase", PASS), Duration.ofMinutes(1));
            assertFalse(Vault.exists());
            assertEquals("[\"fc\"]", r.path("stoppedNodes").toString(), "fc held it open; fd was locked and keeps running");
            c.awaitShutdown();
            assertTrue(NodeInfo.read("fc").isEmpty(), "fc is gone");
            assertTrue(NodeInfo.read("fd").isPresent(), "fd still runs");
            assertFalse(a.service.vault.status().path("unlocked").asBoolean(), "fa let go of the old vault");
        } finally {
            a.close();
            c.close();
            d.close();
        }
    }

    /** Audit M2: no local program may start again with the word alone. As a node verb it needs a lease, a trusted window
     *  or an approval; the window's F4 and a terminal where a person types the word do it in their own process. */
    @Test
    void aLocalProgramCannotForgetWithTheWordAlone() {
        assertEquals(VerbClass.FULL, VerbClass.of("vault", Wire.request("vault", Map.of("do", "forget")).get("args")));
        assertEquals(VerbClass.FULL, VerbClass.of("vault", Wire.request("vault", Map.of("do", "reset")).get("args")));
        Vault.create(PASS.toCharArray());
        var b = serve("fb");
        try {
            var e = assertThrows(NodeException.class, () -> new NodeClient("fb").call("vault",
                    Map.of("do", "forget", "confirm", "RESET"), Duration.ofMinutes(1)));
            assertEquals(Verdict.PASSPHRASE, e.code, e.getMessage());
            assertTrue(Vault.exists(), "nothing changed");
            var r = VaultForget.fromThisProcess();
            assertTrue(r.path("reset").asBoolean(), "from this process, as the window's F4 does it");
            assertFalse(Vault.exists());
        } finally {
            b.close();
        }
    }
}
