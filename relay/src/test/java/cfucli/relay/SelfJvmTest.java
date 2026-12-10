package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** A JVM cfucli starts itself runs with the launcher's flags whichever way it is started, and stays in a test copy's
 *  home. */
class SelfJvmTest {

    @Test
    void theFlagsAreTheLaunchersVmArgs() throws IOException {
        var pom = Files.readString(Path.of("..", "bundle", "pom.xml"));
        var vmArgs = pom.substring(pom.indexOf("<vmArgs>"), pom.indexOf("</vmArgs>"));
        var baked = Pattern.compile("<vmArg>([^<]+)</vmArg>").matcher(vmArgs).results().map(m -> m.group(1)).toList();
        assertEquals(baked, SelfJvm.FLAGS, "bundle/pom.xml vmArgs and SelfJvm.FLAGS must be the same list");
        for (var jrc : List.of("cfucli.jrc", "cfucliapp.jrc")) {
            var line = Files.readAllLines(Path.of("..", "pkg", jrc)).stream().filter(l -> l.startsWith("vm.args=")).findFirst().orElseThrow();
            for (var f : List.of("-XX:+UseSerialGC", "-Xms16m", "-Xmx512m", "-XX:+DisableAttachMechanism")) assertTrue(line.contains(f), jrc + ": " + f);
        }
    }

    @Test
    void javaCarriesTheFlagsAndTheHomeBeforeTheClassPath() {
        var cmd = SelfJvm.viaJava(null, false, List.of("-Dx=y"), Path.of("cfucli.jar"), "cfucli.node.Node", List.of("--node", "n"));
        var cp = cmd.indexOf("-cp");
        assertTrue(cmd.subList(1, cp).containsAll(SelfJvm.FLAGS), cmd.toString());
        assertTrue(cmd.subList(1, cp).contains("-Duser.home=" + System.getProperty("user.home")), cmd.toString());
        assertTrue(cmd.indexOf("-Dx=y") < cp);
        assertEquals(List.of("-cp", "cfucli.jar", "cfucli.node.Node", "--node", "n"), cmd.subList(cp, cmd.size()));
    }

    @Test
    void theExeGetsAForeignHomeAndNothingElse() throws IOException {
        var real = System.getProperty("user.home");
        var exe = Path.of("cfucli.exe");
        var args = List.of("node", "run", "--node", "n");
        try {
            System.setProperty("user.home", System.getenv(Platform.isWindows() ? "USERPROFILE" : "HOME"));
            assertEquals(List.of("cfucli.exe", "node", "run", "--node", "n"),
                    SelfJvm.viaExe(exe, args).stream().filter(a -> !a.equals("-Xjr:aot=false")).toList(), "own home: the exe as it is");
            var scratch = Files.createTempDirectory("selfjvm").toString();
            System.setProperty("user.home", scratch);
            var cmd = SelfJvm.viaExe(exe, args);
            assertTrue(cmd.contains("-Xjr:aot=false"), cmd.toString());
            var vm = cmd.stream().filter(a -> a.startsWith("-Xjr:vm.args=")).findFirst().orElseThrow();
            assertTrue(vm.endsWith(" -Duser.home=" + scratch), vm);
            assertTrue(vm.contains("-XX:+UseSerialGC -Xms16m -Xmx512m"), "replacing vm.args repeats the flags: " + vm);
            assertEquals(args, cmd.subList(cmd.size() - args.size(), cmd.size()));
            System.setProperty("user.home", scratch + " with space");
            assertFalse(SelfJvm.homeFits(), "a home with a space cannot ride in vm.args: java is started instead");
        } finally {
            System.setProperty("user.home", real);
        }
    }
}
