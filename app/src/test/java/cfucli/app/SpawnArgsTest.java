package cfucli.app;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Re-audit 2, R2-4: a contact name, which the other side may have chosen, reaches a new window as one value and never
 *  as an option of its own: spaces, a leading dash, quotes. */
class SpawnArgsTest {

    @Test
    void aNameIsOneValueToTheWindow() {
        var a = AppArgs.parse(List.of(Relaunch.connect("Asha Rao --node evil"), "--node", "n2"));
        assertEquals(AppRole.CONNECT, a.role());
        assertEquals("Asha Rao --node evil", a.sessionId());
        assertEquals("n2", a.node(), "the name did not choose the node");
    }

    @Test
    void aNameThatCouldSplitAWindowsCommandLineIsRefused() {
        for (var bad : List.of("--evil", "-x", "a\" --node \"evil", "a\\", "x\u0007"))
            assertThrows(IllegalArgumentException.class, () -> Relaunch.connect(bad), bad);
    }

    @Test
    void aNewProcessGetsTheNameAsOneArgument() throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", cfucli.relay.Platform.javaExecutable(false)).toString();
        var p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), PrintArgs.class.getName(),
                Relaunch.connect("Asha  Rao --node evil"), "--node", "n2").redirectErrorStream(true).start();
        var out = new String(p.getInputStream().readAllBytes()).lines().filter(l -> l.startsWith("[")).toList();
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        assertEquals(List.of("[--connect=Asha  Rao --node evil]", "[--node]", "[n2]"), out);
    }
}
