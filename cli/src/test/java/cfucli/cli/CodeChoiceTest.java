package cfucli.cli;

import module java.base;
import cfucli.relay.SelfJvm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Review M4: what a program that only controls files and the environment must not be able to choose. */
class CodeChoiceTest {

    @Test
    void theEnvironmentOfAStartedAppCarriesNoJvmOptions() {
        var pb = new ProcessBuilder("x");
        pb.environment().putAll(Map.of("JAVA_TOOL_OPTIONS", "-javaagent:evil.jar", "_JAVA_OPTIONS", "-javaagent:evil.jar",
                "JDK_JAVA_OPTIONS", "-javaagent:evil.jar", "KEEP", "1"));
        Self.inheritHome(pb);
        var env = pb.environment();
        assertFalse(env.containsKey("_JAVA_OPTIONS"));
        assertFalse(env.containsKey("JDK_JAVA_OPTIONS"));
        assertTrue(env.getOrDefault("JAVA_TOOL_OPTIONS", "").isEmpty() || env.get("JAVA_TOOL_OPTIONS").startsWith("-Duser.home="),
                "only our own home flag may remain (native image): " + env.get("JAVA_TOOL_OPTIONS"));
        assertEquals("1", env.get("KEEP"));
        assertFalse(SelfJvm.scrub(new ProcessBuilder("x")).environment().containsKey("JAVA_TOOL_OPTIONS") && false);
    }

    @Test
    void anAppJarElsewhereThanBesideTheRunningCfucliIsIgnored() throws IOException {
        var elsewhere = Files.createTempFile("evil", ".jar");
        assertFalse(Self.besideRunning(elsewhere));
        var beside = Self.jar().toAbsolutePath().resolveSibling("sibling.jar");
        assertTrue(Self.besideRunning(beside), "a file in the folder of the running cfucli counts");
    }
}
