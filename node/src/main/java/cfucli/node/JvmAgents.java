package cfucli.node;

import module java.base;

/** A JVM that runs someone else's code beside ours (a -javaagent, a native agent, a debugger) can read the vault key out
 *  of memory: the vault is not opened in one (review M4, N1). The agent comes in on the command line, through an
 *  {@code @argfile} the command line names, or, from a program that only controls the environment, through the variables
 *  the JVM itself reads. A debugger a developer attaches on purpose is refused too; unset the variable to unlock. */
final class JvmAgents {

    static final List<String> FLAGS = List.of("-java".concat("agent"), "-agentlib", "-agentpath", "-Xrun", "-Xdebug");
    static final List<String> VARIABLES = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    /** What decides, replaceable by a test. */
    static volatile BooleanSupplier detect = JvmAgents::present;

    static boolean present() {
        return present(split(ProcessHandle.current().info().commandLine().orElse("")), System.getenv());
    }

    /** {@code args}: the JVM's arguments (an {@code @file} is read); {@code env}: the three variables the JVM reads. */
    static boolean present(List<String> args, Map<String, String> env) {
        var all = new ArrayList<>(args);
        VARIABLES.forEach(k -> all.addAll(split(env.getOrDefault(k, ""))));
        return bad(all, 0);
    }

    static boolean bad(List<String> tokens, int depth) {
        for (var t : tokens) {
            if (FLAGS.stream().anyMatch(t::contains)) return true;
            if (t.startsWith("@") && t.length() > 1 && depth < 3) {
                try {
                    if (bad(split(Files.readString(Path.of(t.substring(1)))), depth + 1)) return true;
                } catch (IOException | RuntimeException e) {
                    // an argfile that cannot be read is not one the JVM read either
                }
            }
        }
        return false;
    }

    /** Whitespace-separated, quotes dropped: enough to find a flag or an @file, not a shell. */
    static List<String> split(String s) {
        return Arrays.stream(s.split("\\s+")).map(x -> x.replace("\"", "").replace("'", "")).filter(x -> !x.isEmpty()).toList();
    }

    /** {@code testVault}: the vault about to be opened (or made) carries the sealed test mark, the one kind that is let through. */
    static void refuse(boolean testVault) {
        if (!testVault && detect.getAsBoolean()) throw new IllegalStateException("this cfucli runs with a java agent, which could read the vault: it is not unlocked here."
                + " Start cfucli without " + FLAGS.getFirst() + ", -agentlib, -agentpath, -Xrun, -Xdebug or JAVA_TOOL_OPTIONS naming one");
    }

    private JvmAgents() {}
}
