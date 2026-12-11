package cfucli.node;

import module java.base;
import cfucli.relay.Vault;
import leasegate.core.access.ProcessTree;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001C: the app holds the node in its own process, and a hosted shell is a child of the app. Being a child of the
 *  app, or being the app itself over the pipe, must not be trust: the gate treats the child like any other caller, and
 *  only the exact app process may name a window it just started. */
class ChildOfAppGatedTest {

    static String home;
    static Process child;
    static PeerIdentity kid;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("child-gate-test").toString());
        Vault.create("correct horse".toCharArray());
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), IdleJvm.class.getName()).start();
        kid = PeerIdentity.resolve(child.pid());
    }

    @AfterAll
    static void restore() {
        child.destroy();
        System.setProperty("user.home", home);
    }

    @Test
    void aChildProcessOfTheAppIsGatedLikeAnyoneElse() {
        var gate = new NodeGate(() -> VaultState.PRESENT, p -> {});
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        gate.windows.add(me);
        assertEquals("allowed", gate.admit(me, () -> ProcessTree.rawChain(me.pid()), "exec", Wire.request("exec", Map.of()).get("args"), null, () -> {}) instanceof Verdict.Refuse ? "refused" : "allowed",
                "the trusted parent itself passes");
        var args = Wire.request("exec", Map.of()).get("args");
        var verdict = gate.admit(kid, () -> ProcessTree.rawChain(kid.pid()), "exec", args, null, () -> {});
        assertInstanceOf(Verdict.Refuse.class, verdict, "a child of the app gets no free pass");
        assertEquals(Verdict.PASSPHRASE, ((Verdict.Refuse) verdict).code());
    }

    @Test
    void trustingTheOwnProcessDoesNotCoverItsChildren() {
        var gate = new NodeGate(() -> VaultState.PRESENT, p -> {});
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        gate.windows.add(me);
        assertTrue(gate.trustedWindow(me));
        assertFalse(gate.trustedWindow(kid), "a child of the app is not the app");
    }

    /** Review I3: a pid the OS handed to a later process is not the trusted process: trust is pid AND start time. */
    @Test
    void aReusedPidIsNotTheTrustedProcess() {
        var gate = new NodeGate(() -> VaultState.PRESENT, p -> {});
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        gate.windows.add(me);
        var sameNumberOtherStart = new PeerIdentity(me.pid(), me.imagePath(), me.startInstant().map(s -> s.plusSeconds(60)));
        assertFalse(gate.trustedWindow(sameNumberOtherStart), "same pid, another start time");
        assertFalse(gate.trustedWindow(me), "and the entry was dropped on the mismatch");
        var noStart = new PeerIdentity(me.pid(), me.imagePath(), Optional.empty());
        gate.windows.add(me);
        assertFalse(gate.trustedWindow(noStart), "a caller whose start time is unknown is not covered");
    }
}
