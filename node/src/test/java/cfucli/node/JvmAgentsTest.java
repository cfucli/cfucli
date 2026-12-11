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

    /** N5: the environment is an allow-list (home options only); anything else can load code without any of the five flags. */
    @Test
    void anythingButHomeOptionsInTheEnvironmentIsRefusedAsEnv() {
        for (var v : List.of("-XX:VMOptionsFile=C:/x/o.txt", "--patch-module java.base=C:/x", "-Xbootclasspath/a:C:/x.jar", "-Djava.system.class.loader=evil.Loader",
                "-Duser.home=/x -Dfoo=1", "-Xmx9g", "@C:/x/args.txt"))
            for (var k : JvmAgents.VARIABLES)
                assertEquals(JvmAgents.Source.ENV, JvmAgents.classify(List.of("java"), Map.of(k, v)), k + "=" + v);
        assertEquals("JDK_JAVA_OPTIONS", JvmAgents.envOffender(Map.of("JAVA_TOOL_OPTIONS", "-Duser.home=/x", "JDK_JAVA_OPTIONS", "-Xmx1g")));
        for (var ok : List.of("", "   ", "-Duser.home=/scratch", "-Duser.home=\"C:/Users/A B/c\"", "-Duser.home=/a -Duser.home=/b"))
            assertEquals(JvmAgents.Source.NONE, JvmAgents.classify(List.of("java", "-Xmx512m"), Map.of("JAVA_TOOL_OPTIONS", ok)), "[" + ok + "]");
    }

    /** N5: on the command line an @argfile or an options file is unknown, so refused for a real vault (a marked one may go on). */
    @Test
    void anArgfileOrVmOptionsFileOnTheCommandLineIsUnknown() {
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(List.of("java", "@C:/x/args.txt", "-jar", "c.jar"), Map.of()));
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(List.of("java", "-XX:VMOptionsFile=C:/x/o.txt"), Map.of()));
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(List.of("java", "-XX:Flags=.hotspotrc"), Map.of()));
        JvmAgents.source = () -> JvmAgents.Source.COMMAND_LINE;
        assertThrows(IllegalStateException.class, () -> JvmAgents.refuse(false));
        assertDoesNotThrow(() -> JvmAgents.refuse(true));
    }

    /** A program argument that starts with @ (a contact or file named @alice) is the program's, not an @argfile. */
    @Test
    void onlyTheJvmsOwnOptionsAreLookedAtNotTheProgramsArguments() {
        var j = "C:\\Program Files\\jdk\\bin\\java.exe";
        assertEquals(JvmAgents.Source.NONE, JvmAgents.classify(JvmAgents.jvmOptions(List.of("C:\\Program", "Files\\jdk\\bin\\java.exe", "-Xmx1g", "-cp", "a.jar", "cfucli.cli.CfuCli", "contact", "show", "@alice")), Map.of()));
        assertEquals(JvmAgents.Source.NONE, JvmAgents.classify(JvmAgents.jvmOptions(List.of(j, "-jar", "cfucli.jar", "get", "@alice", "-javaagent:notmine")), Map.of()));
        assertEquals(JvmAgents.Source.NONE, JvmAgents.classify(JvmAgents.jvmOptions(List.of("C:\\x\\cfucli.exe", "contact", "@alice")), Map.of()), "the jr exe: no java options on its command line");
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(JvmAgents.jvmOptions(List.of(j, "@C:/x/args.txt", "-cp", "a.jar", "cfucli.cli.CfuCli", "status")), Map.of()), "a real @argfile before the main class");
        assertEquals(JvmAgents.Source.COMMAND_LINE, JvmAgents.classify(JvmAgents.jvmOptions(List.of("java", "-cp", "a.jar", "-javaagent:x.jar", "cfucli.cli.CfuCli")), Map.of()));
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
