package cfucli.node;

import module java.base;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001C part A: a java agent is refused for every vault except one carrying the sealed test mark, and the mark is
 *  set only with the passphrase. The mark sits in the encrypted contents, so it survives re-encryption. */
class TestVaultTest {

    static final String PASS = "correct horse battery";
    String home;

    @BeforeEach
    void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("test-vault-test").toString());
    }

    @AfterEach
    void restore() {
        JvmAgents.source = JvmAgents::actual;
        System.setProperty("user.home", home);
    }

    static com.fasterxml.jackson.databind.JsonNode args(String verb, Map<String, Object> m) {
        return Wire.request(verb, m).get("args");
    }

    @Test
    void aRealVaultIsRefusedInAnAgentJvmByEveryWayItOpens() {
        var key = Vault.create(PASS.toCharArray()).handoverKey();
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        var v = new NodeVault();
        var unlock = assertThrows(IllegalStateException.class, () -> v.unlock(args("unlock", Map.of("passphrase", PASS, "create", false))));
        assertTrue(unlock.getMessage().contains("java agent"), unlock.getMessage());
        var prove = assertThrows(IllegalStateException.class, () -> v.prove(PASS.toCharArray()));
        assertTrue(prove.getMessage().contains("java agent"), prove.getMessage());
        var with = assertThrows(IllegalStateException.class, () -> v.openWith(key.clone()));
        assertTrue(with.getMessage().contains("java agent"), with.getMessage());
        assertNull(v.open, "nothing was kept open");
    }

    @Test
    void aTestVaultIsLetInAnAgentJvmByEveryWayItOpens() {
        var made = Vault.create(PASS.toCharArray(), true);
        var key = made.handoverKey();
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        var a = new NodeVault();
        var st = a.unlock(args("unlock", Map.of("passphrase", PASS, "create", false)));
        assertTrue(st.path("unlocked").asBoolean());
        assertTrue(st.path("testVault").asBoolean(), "the status says plainly that this is a test vault");
        var b = new NodeVault();
        assertTrue(b.prove(PASS.toCharArray()));
        assertNotNull(b.open);
        var c = new NodeVault();
        c.openWith(key.clone());
        assertNotNull(c.open);
    }

    @Test
    void aRealVaultShowsNoMark() {
        Vault.create(PASS.toCharArray());
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        var st = new NodeVault().unlock(args("unlock", Map.of("passphrase", PASS, "create", false)));
        assertFalse(st.has("testVault"));
    }

    @Test
    void makingAVaultUnderAnAgentNeedsTheTestFlag() {
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        var real = assertThrows(IllegalStateException.class, () -> new NodeVault().unlock(args("unlock", Map.of("passphrase", PASS, "create", true))));
        assertTrue(real.getMessage().contains("java agent"), real.getMessage());
        assertFalse(Vault.exists(), "no real vault was written under an agent");
        var st = new NodeVault().unlock(args("unlock", Map.of("passphrase", PASS, "create", true, "test", true)));
        assertTrue(st.path("testVault").asBoolean());
    }

    @Test
    void markingNeedsThePassphraseAndOnlyThenAnAgentIsLetIn() {
        Vault.create(PASS.toCharArray());
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        var nv = new NodeVault();
        nv.unlock(args("unlock", Map.of("passphrase", PASS, "create", false)));
        assertThrows(SecurityException.class, () -> nv.op(args("vault", Map.of("do", "mark-test", "passphrase", "not the passphrase"))));
        assertThrows(SecurityException.class, () -> nv.op(args("vault", Map.of("do", "mark-test", "passphrase", ""))));
        assertFalse(nv.open.isTest(), "a wrong passphrase marks nothing");
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertThrows(IllegalStateException.class, () -> new NodeVault().prove(PASS.toCharArray()), "still a real vault");
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        var st = nv.op(args("vault", Map.of("do", "mark-test", "passphrase", PASS)));
        assertTrue(st.path("testVault").asBoolean());
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertNotNull(assertDoesNotThrow(() -> {
            var other = new NodeVault();
            other.prove(PASS.toCharArray());
            return other.open;
        }), "marked, so an agent JVM may open it");
    }

    @Test
    void aLockedNodeCannotBeMarked() {
        Vault.create(PASS.toCharArray());
        assertThrows(IllegalStateException.class, () -> new NodeVault().op(args("vault", Map.of("do", "mark-test", "passphrase", PASS))));
        assertFalse(Vault.open(PASS.toCharArray()).isTest());
    }

    @Test
    void theMarkSurvivesAPassphraseChangeAndOtherSecretsBeingWritten() {
        var v = Vault.create(PASS.toCharArray());
        v.markTest();
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        var nv = new NodeVault();
        nv.unlock(args("unlock", Map.of("passphrase", PASS, "create", false)));
        nv.op(args("vault", Map.of("do", "passphrase", "passphrase", PASS, "newPassphrase", "another long phrase")));
        // what an older cfucli does with a secret it does not know: it writes its own and keeps the rest
        nv.open.change(d -> d.withSecret("other", Map.of("a", "b")));
        nv.open.change(d -> d.withSecret("other", null));
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        var later = new NodeVault();
        later.unlock(args("unlock", Map.of("passphrase", "another long phrase", "create", false)));
        assertTrue(later.open.isTest(), "the mark is inside the re-encrypted contents");
    }

    static void editHeader(java.util.function.Consumer<com.fasterxml.jackson.databind.node.ObjectNode> f) throws IOException {
        var m = new com.fasterxml.jackson.databind.ObjectMapper();
        var n = (com.fasterxml.jackson.databind.node.ObjectNode) m.readTree(Files.readString(Vault.path()));
        f.accept(n);
        Files.writeString(Vault.path(), n.toString());
    }

    /** The mark is in the header in the clear and bound into the tag: put onto a real vault it makes the tag fail, even
     *  where the agent check lets a marked header through. */
    @Test
    void aMarkForgedOntoARealVaultFailsToOpen() throws IOException {
        Vault.create(PASS.toCharArray());
        editHeader(n -> n.put("test", true));
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        var nv = new NodeVault();
        assertThrows(SecurityException.class, () -> nv.unlock(args("unlock", Map.of("passphrase", PASS, "create", false))), "the header says test, the tag says it is not");
        assertNull(nv.open);
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        assertThrows(SecurityException.class, () -> Vault.open(PASS.toCharArray()));
    }

    @Test
    void aMarkRemovedFromATestVaultFailsToOpenToo() throws IOException {
        Vault.create(PASS.toCharArray(), true);
        editHeader(n -> n.remove("test"));
        assertThrows(SecurityException.class, () -> Vault.open(PASS.toCharArray()));
    }

    /** A wrong passphrase would say "not right" if a key had been derived; the agent refusal comes instead. */
    @Test
    void aRealVaultUnderAnAgentIsRefusedBeforeAnyKeyIsDerived() {
        Vault.create(PASS.toCharArray());
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertNotNull(AgentRefusal.reason());
        var nv = new NodeVault();
        assertTrue(nv.status().path("refused").asText().contains("java agent"), "status says why before a passphrase is asked");
        var e = assertThrows(IllegalStateException.class, () -> nv.unlock(args("unlock", Map.of("passphrase", "x-not-the-passphrase", "create", false))));
        assertTrue(e.getMessage().contains("java agent"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> nv.prove("x-not-the-passphrase".toCharArray()));
        assertThrows(IllegalStateException.class, () -> nv.openWith(new byte[32]));
    }

    /** H1: an agent from the environment is refused whatever the file says, before any prompt: a mark forged onto the file,
     *  or a real test vault, gets no exemption. The passphrase is never used (a wrong one would otherwise say "not right"). */
    @Test
    void anAgentFromTheEnvironmentIsRefusedBeforeAnyPromptWhateverTheHeaderSays() throws IOException {
        Vault.create(PASS.toCharArray());
        editHeader(n -> n.put("test", true));
        JvmAgents.source = () -> JvmAgents.Source.ENV;
        assertNotNull(AgentRefusal.reason(), "the unlock screens see the refusal first");
        var nv = new NodeVault();
        assertTrue(nv.status().path("refused").asText().contains("environment"));
        assertTrue(nv.status().has("agent"), "and a warning that an agent is there");
        var e = assertThrows(IllegalStateException.class, () -> nv.unlock(args("unlock", Map.of("passphrase", "x-not-the-passphrase", "create", false))));
        assertTrue(e.getMessage().contains("environment"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> nv.prove(PASS.toCharArray()));
        assertNull(nv.open);
    }

    @Test
    void aGenuineTestVaultIsStillRefusedWhenTheAgentComesFromTheEnvironment() {
        Vault.create(PASS.toCharArray(), true);
        JvmAgents.source = () -> JvmAgents.Source.ENV;
        assertNotNull(AgentRefusal.reason());
        assertThrows(IllegalStateException.class, () -> new NodeVault().unlock(args("unlock", Map.of("passphrase", PASS, "create", false))));
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertNull(AgentRefusal.reason(), "the same vault with the agent on the command line");
        assertNotNull(AgentRefusal.warning());
        assertDoesNotThrow(() -> new NodeVault().unlock(args("unlock", Map.of("passphrase", PASS, "create", false))));
    }

    /** M1: with no vault file the create dialog and a creating unlock are refused too, before a new passphrase is typed. */
    @Test
    void theCreateDialogIsRefusedInAnAgentJvmBeforeAPassphraseIsTyped() {
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertFalse(Vault.exists());
        assertNotNull(AgentRefusal.reason());
        assertTrue(new NodeVault().status().has("refused"));
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        assertNull(AgentRefusal.reason());
        assertNull(AgentRefusal.warning());
    }

    @Test
    void aMarkedHeaderIsAskedAndOpened() {
        Vault.create(PASS.toCharArray(), true);
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertNull(AgentRefusal.reason());
        assertFalse(new NodeVault().status().has("refused"));
        assertThrows(SecurityException.class, () -> new NodeVault().prove("x-not-the-passphrase".toCharArray()), "it asks, and checks");
        assertTrue(Vault.headerTest());
    }}
