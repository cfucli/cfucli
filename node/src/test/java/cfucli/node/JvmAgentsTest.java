package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review M4 and N1: the vault is not opened in a JVM that runs an agent, by any of the three ways it opens. */
class JvmAgentsTest {

    @AfterEach
    void real() {
        JvmAgents.source = JvmAgents::actual;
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

    /** H1: an agent counts as the command line's only when no variable names one; the environment wins when both occur. */
    @Test
    void theSourceOfAnAgentIsToldFromTheEnvironmentAndTheCommandLine() throws IOException {
        var cmd = List.of("java", "-javaagent:x.jar", "-jar", "cfucli.jar");
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(cmd, Map.of()));
        assertEquals(JvmAgents.Source.ENV, JvmAgents.classify(List.of("java", "-jar", "cfucli.jar"), Map.of("JAVA_TOOL_OPTIONS", "-javaagent:x.jar")));
        assertEquals(JvmAgents.Source.ENV, JvmAgents.classify(List.of("java"), Map.of("_JAVA_OPTIONS", "-agentlib:jdwp=transport=dt_socket")));
        var evil = Files.createTempFile("args", ".txt");
        Files.writeString(evil, "-javaagent:evil.jar");
        assertEquals(JvmAgents.Source.ENV, JvmAgents.classify(List.of("java"), Map.of("JDK_JAVA_OPTIONS", "@" + evil)), "an argfile the environment names");
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(List.of("java", "@" + evil), Map.of()), "an argfile the command line names");
        assertEquals(JvmAgents.Source.ENV, JvmAgents.classify(cmd, Map.of("JAVA_TOOL_OPTIONS", "-javaagent:y.jar")), "both: the environment decides");
        assertEquals(JvmAgents.Source.NONE, JvmAgents.classify(List.of("java", "-Xmx1g"), Map.of("JAVA_TOOL_OPTIONS", "-Duser.home=/x")));
    }

    @Test
    void aHomeFlagAloneIsNotAnAgent() {
        assertFalse(JvmAgents.present(List.of("java", "-Xmx512m", "-cp", "a.jar", "x.Main"), Map.of("JAVA_TOOL_OPTIONS", "-Duser.home=/scratch")));
    }


    @Test
    void withoutAnAgentTheRefusalIsNotWhatStopsThem() {
        JvmAgents.source = () -> JvmAgents.Source.NONE;
        var v = new NodeVault();
        var e = assertThrows(RuntimeException.class, () -> v.openWith(new byte[32]));
        assertFalse(String.valueOf(e.getMessage()).contains("java agent"), "a bad key fails for its own reason: " + e);
    }
}
