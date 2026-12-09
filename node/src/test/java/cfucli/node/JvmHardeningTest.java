package cfucli.node;

import module java.base;
import cfucli.relay.Platform;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit H3: one jcmd command read every secret out of a node or window (GC.heap_dump through the attach API). Every
 *  JVM cfucli starts carries Platform.JVM_HARDENING, and with it jcmd cannot attach; an ordinary JVM next to it shows
 *  that the check is real. The jr launcher (bundle/pom.xml) and the dist folder's .jrc files carry the same flags. */
class JvmHardeningTest {

    static final Path JCMD = Path.of(System.getProperty("java.home"), "bin", Platform.isWindows() ? "jcmd.exe" : "jcmd");

    static Process idle(List<String> flags) throws IOException {
        var cmd = new ArrayList<String>(List.of(Path.of(System.getProperty("java.home"), "bin", Platform.javaExecutable(false)).toString()));
        cmd.addAll(flags);
        cmd.addAll(List.of("-cp", System.getProperty("java.class.path"), IdleJvm.class.getName()));
        var p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        var line = new BufferedReader(new InputStreamReader(p.getInputStream())).readLine();
        assertEquals("ready", line);
        return p;
    }

    static int jcmd(long pid) throws Exception {
        var p = new ProcessBuilder(JCMD.toString(), String.valueOf(pid), "VM.version").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertTrue(p.waitFor(60, TimeUnit.SECONDS), "jcmd hung");
        return p.exitValue();
    }

    @Test
    void jcmdCannotAttachToAJvmStartedTheWayCfucliStartsThem() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(JCMD), "no jcmd in this JDK");
        var plain = idle(List.of());
        var hardened = idle(Platform.JVM_HARDENING);
        try {
            assertEquals(0, jcmd(plain.pid()), "the control: jcmd reaches an ordinary JVM");
            assertNotEquals(0, jcmd(hardened.pid()), "jcmd must not attach to a cfucli JVM");
        } finally {
            plain.destroyForcibly();
            hardened.destroyForcibly();
        }
    }

    @Test
    void everyLauncherCarriesTheFlags() throws IOException {
        var node = NodeClient.nodeCommand(null, Path.of("cfucli.jar"), "n");
        assertTrue(node.containsAll(Platform.JVM_HARDENING), node.toString());
        assertTrue(node.indexOf(Platform.JVM_HARDENING.getFirst()) < node.indexOf("-cp"), "a JVM option, before the class path");
        var root = Path.of("..").toAbsolutePath().normalize();
        var pom = Files.readString(root.resolve("bundle/pom.xml"));
        for (var flag : Platform.JVM_HARDENING) {
            assertTrue(pom.contains("<vmArg>" + flag + "</vmArg>"), "bundle/pom.xml vmArgs: " + flag);
            for (var jrc : List.of("pkg/cfucli.jrc", "pkg/cfucliapp.jrc"))
                assertTrue(Files.readAllLines(root.resolve(jrc)).stream().anyMatch(l -> l.startsWith("vm.args=") && l.contains(flag)), jrc + ": " + flag);
        }
    }
}
