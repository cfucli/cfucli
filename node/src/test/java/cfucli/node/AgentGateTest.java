package cfucli.node;

import module java.base;
import cfucli.relay.Vault;
import leasegate.core.access.ProcessTree;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review N7 and N6: while the vault would be refused in this JVM, the gate raises no approval window and no passphrase
 *  prompt, and the cli's own JVM is refused when its options come from the environment. */
class AgentGateTest {

    String home;

    @BeforeEach
    void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("agent-gate-test").toString());
        Vault.create("correct horse battery".toCharArray());
    }

    @AfterEach
    void restore() {
        JvmAgents.source = JvmAgents::actual;
        System.setProperty("user.home", home);
    }

    Verdict admit(boolean[] asked) {
        var gate = new NodeGate(() -> VaultState.PRESENT, p -> {});
        gate.localApprover((Approver) java.lang.reflect.Proxy.newProxyInstance(Approver.class.getClassLoader(), new Class<?>[]{Approver.class}, (proxy, m, a) -> {
            if (m.getName().equals("attest") || m.getName().equals("trust")) asked[0] = true;
            return m.getReturnType() == boolean.class ? (Object) false : m.getReturnType() == Optional.class ? Optional.empty() : null;
        }));
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        return gate.admit(me, () -> ProcessTree.rawChain(me.pid()), "exec", Wire.request("exec", Map.of()).get("args"), null, () -> {});
    }

    @Test
    void underARefusalNoApprovalWindowAndNoPassphrasePromptIsRaised() {
        for (var s : List.of(JvmAgents.Source.ENV, JvmAgents.Source.COMMAND_LINE)) {
            JvmAgents.source = () -> s;
            var asked = new boolean[1];
            var v = admit(asked);
            var r = assertInstanceOf(Verdict.Refuse.class, v, "" + s);
            assertEquals(Verdict.AGENT, r.code(), "a code the cli never answers with a passphrase prompt");
            assertFalse(asked[0]);
        }
    }

    @Test
    void theClisOwnEnvironmentOptionsAreRefusedNotJustWarned() {
        JvmAgents.source = () -> JvmAgents.Source.ENV;
        assertNotNull(AgentRefusal.ownEnvRefusal());
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertNull(AgentRefusal.ownEnvRefusal(), "an agent on the command line of a test runner's cli only warns");
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        assertNull(AgentRefusal.ownEnvRefusal());
    }
}
