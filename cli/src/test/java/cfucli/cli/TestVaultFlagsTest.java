package cfucli.cli;

import org.junit.jupiter.api.*;
import picocli.CommandLine;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001C review: the verbs that make or mark a TEST vault exist for test runners and are refused, before anything is
 *  asked or any node is started, in a cli that has no java agent on its own command line. */
class TestVaultFlagsTest {

    @Test
    void testVaultAtCreationIsRefusedWithoutACommandLineAgent() {
        assertEquals(Exits.USAGE, new CommandLine(new UnlockCmd()).execute("--test-vault"));
    }

    @Test
    void markTestIsRefusedWithoutACommandLineAgent() {
        assertEquals(Exits.USAGE, new CommandLine(new VaultMarkTestCmd()).execute());
    }
}
