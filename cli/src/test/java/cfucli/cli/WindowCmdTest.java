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
        assertEquals(List.of("--node", "default-2", "--connect=ben").stream().sorted().toList(), cmd.args().stream().sorted().toList());
    }

    /** Re-audit 2, R2-4: a name the other side chose stays one value, whatever it looks like. */
    @Test
    void aContactNameIsOneValueEvenWhenItLooksLikeAnOption() {
        var cmd = new WindowCmd();
        new CommandLine(cmd).parseArgs("--connect=--node evil x", "--node", "default-2");
        assertEquals("--node evil x", cmd.connect);
        assertEquals("default-2", cmd.node);
        assertTrue(cmd.args().contains("--connect=--node evil x"), cmd.args().toString());
    }

    @Test
    void theTrayIsStartedHiddenWithBackground() {
        var cmd = new WindowCmd();
        new CommandLine(cmd).parseArgs("--tray", "--background");
        assertEquals(List.of("--tray", "--background"), cmd.args());
    }

    @Test
    void theAppIsStartedAsTrayAndBackgroundWithTheHomeOfThisProcess() {
        var cmd = Launch.appCommand();
        assertTrue(cmd.containsAll(List.of("--tray", "--background")), cmd.toString());
        assertTrue(cmd.contains(AppJar.MAIN), "run from a jar: java with the app's main class, " + cmd);
        assertTrue(cmd.contains("-Duser.home=" + System.getProperty("user.home")));
    }

    @Test
    void everyRoleTheHomeScreenStartsIsKnown() {
        for (var role : List.of("--host", "--tray", "--join")) assertDoesNotThrow(() -> new CommandLine(new WindowCmd()).parseArgs(role, "--node", "default-2"));
    }
}
