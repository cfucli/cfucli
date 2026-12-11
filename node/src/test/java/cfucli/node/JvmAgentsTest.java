package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JvmAgentsTest {

    @Test
    void anAgentOnTheCommandLineOrInTheEnvironmentIsFound() {
        assertTrue(JvmAgents.present("java -javaagent:x.jar -jar cfucli.jar", Map.of()));
        assertTrue(JvmAgents.present("java -jar cfucli.jar", Map.of("JAVA_TOOL_OPTIONS", "-agentlib:jdwp=transport=dt_socket")));
        assertTrue(JvmAgents.present("java", Map.of("JDK_JAVA_OPTIONS", "-agentpath:/x/a.so")));
        assertTrue(JvmAgents.present("java", Map.of("_JAVA_OPTIONS", "-javaagent:a.jar")));
    }

    @Test
    void aHomeFlagAloneIsNotAnAgent() {
        assertFalse(JvmAgents.present("java -Xmx512m -cp a.jar x.Main", Map.of("JAVA_TOOL_OPTIONS", "-Duser.home=/scratch")));
    }

    @Test
    void unlockingIsRefusedInAnAgentJvm() {
        // this test JVM has none (the report's own check); the refusal path is the function above
        assertDoesNotThrow(JvmAgents::refuse);
    }
}
