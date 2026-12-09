package cfucli.cli;

import module java.base;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import static org.junit.jupiter.api.Assertions.*;

/** The window verb has to accept every option the window itself starts a second window with. */
class WindowCmdTest {

    @Test
    void connectIsPassedToTheWindow() {
        var cmd = new WindowCmd();
        new CommandLine(cmd).parseArgs("--connect", "ben", "--node", "default-2");
        assertEquals(List.of("--node", "default-2", "--connect", "ben").stream().sorted().toList(), cmd.args().stream().sorted().toList());
        assertTrue(cmd.args().containsAll(List.of("--connect", "ben")));
    }

    @Test
    void everyRoleTheHomeScreenStartsIsKnown() {
        for (var role : List.of("--host", "--tray", "--join")) assertDoesNotThrow(() -> new CommandLine(new WindowCmd()).parseArgs(role, "--node", "default-2"));
    }
}
