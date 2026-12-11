package cfucli.node;

import module java.base;

/** A JVM that runs someone else's code beside ours (a -javaagent, a native agent) can read the vault key out of memory:
 *  the vault is not opened in one (review M4). The agent comes in on the command line or, from a program that only
 *  controls the environment, through the variables the JVM itself reads. A debugger a developer attaches on purpose
 *  is refused too; unset the variable to unlock. */
final class JvmAgents {

    static final List<String> FLAGS = List.of("-javaagent", "-agentlib", "-agentpath");
    static final List<String> VARIABLES = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    static boolean present() {
        return present(ProcessHandle.current().info().commandLine().orElse(""), System.getenv());
    }

    static boolean present(String commandLine, Map<String, String> env) {
        return Stream.concat(Stream.of(commandLine), VARIABLES.stream().map(k -> env.getOrDefault(k, "")))
                .anyMatch(s -> FLAGS.stream().anyMatch(s::contains));
    }

    static void refuse() {
        if (present()) throw new IllegalStateException("this cfucli runs with a java agent, which could read the vault: it is not unlocked here."
                + " Start cfucli without -javaagent, -agentlib, -agentpath or JAVA_TOOL_OPTIONS naming one");
    }

    private JvmAgents() {}
}
