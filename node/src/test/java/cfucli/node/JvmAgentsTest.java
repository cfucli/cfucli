package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review M4 and N1: the vault is not opened in a JVM that runs an agent, by any of the three ways it opens. */
class JvmAgentsTest {

    @AfterEach
    void real() {
        JvmAgents.detect = JvmAgents::present;
    }

    @Test
    void anAgentInTheArgumentsOrTheEnvironmentIsFound() {
        assertTrue(JvmAgents.present(List.of("java", "-javaagent:x.jar", "-jar", "cfucli.jar"), Map.of()));
        assertTrue(JvmAgents.present(List.of("java", "-Xrunjdwp:transport=dt_socket"), Map.of()));
        assertTrue(JvmAgents.present(List.of("java", "-Xdebug"), Map.of()));
        assertTrue(JvmAgents.present(List.of("java"), Map.of("JAVA_TOOL_OPTIONS", "-agentlib:jdwp=transport=dt_socket")));
        assertTrue(JvmAgents.present(List.of("java"), Map.of("JDK_JAVA_OPTIONS", "-agentpath:/x/a.so")));
        assertTrue(JvmAgents.present(List.of("java"), Map.of("_JAVA_OPTIONS", "-javaagent:a.jar")));
    }

    @Test
    void anArgfileIsReadAndSoIsOneNamedInTheEnvironment() throws IOException {
        var evil = Files.createTempFile("args", ".txt");
        Files.writeString(evil, "-Xmx512m\n-javaagent:\"C:/x y/evil.jar\"\n");
        assertTrue(JvmAgents.present(List.of("java", "@" + evil), Map.of()));
        assertTrue(JvmAgents.present(List.of("java"), Map.of("JDK_JAVA_OPTIONS", "@" + evil)));
        var nested = Files.createTempFile("outer", ".txt");
        Files.writeString(nested, "@" + evil);
        assertTrue(JvmAgents.present(List.of("@" + nested), Map.of()), "an argfile that names an argfile");
        var clean = Files.createTempFile("clean", ".txt");
        Files.writeString(clean, "-Xmx512m -Dfoo=bar");
        assertFalse(JvmAgents.present(List.of("java", "@" + clean), Map.of()));
    }

    @Test
    void aHomeFlagAloneIsNotAnAgent() {
        assertFalse(JvmAgents.present(List.of("java", "-Xmx512m", "-cp", "a.jar", "x.Main"), Map.of("JAVA_TOOL_OPTIONS", "-Duser.home=/scratch")));
    }

    /** Each way the vault opens asks first. With the detector saying "agent", none of them opens or reaches the vault file. */
    @Test
    void unlockProveAndOpenWithAllRefuseInAnAgentJvm() {
        JvmAgents.detect = () -> true;
        var v = new NodeVault();
        var unlock = assertThrows(IllegalStateException.class, () -> v.unlock(Wire.request("unlock", Map.of("passphrase", "x", "create", false)).get("args")));
        assertTrue(unlock.getMessage().contains("java agent"), unlock.getMessage());
        var prove = assertThrows(IllegalStateException.class, () -> v.prove("x".toCharArray()));
        assertTrue(prove.getMessage().contains("java agent"), prove.getMessage());
        var with = assertThrows(IllegalStateException.class, () -> v.openWith(new byte[32]));
        assertTrue(with.getMessage().contains("java agent"), with.getMessage());
        assertNull(v.open, "nothing was opened");
    }

    @Test
    void withoutAnAgentTheRefusalIsNotWhatStopsThem() {
        JvmAgents.detect = () -> false;
        var v = new NodeVault();
        var e = assertThrows(RuntimeException.class, () -> v.openWith(new byte[32]));
        assertFalse(String.valueOf(e.getMessage()).contains("java agent"), "a bad key fails for its own reason: " + e);
    }
}
