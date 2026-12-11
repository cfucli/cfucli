package cfucli.node;

import module java.base;

/** A JVM that runs someone else's code beside ours (a -javaagent, a native agent, a debugger) can read the vault key out
 *  of memory: the vault is not opened in one (review M4, N1). The agent comes in on the command line, through an
 *  {@code @argfile} the command line names, or, from a program that only controls the environment, through the variables
 *  the JVM itself reads. A debugger a developer attaches on purpose is refused too; unset the variable to unlock. */
final class JvmAgents {

    static final List<String> FLAGS = List.of("-javaagent", "-agentlib", "-agentpath", "-Xrun", "-Xdebug");
    static final List<String> VARIABLES = List.of("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    /** Where an agent comes from. COMMAND_LINE: named on the java command line itself (what the user's own launcher, or a
     *  test harness that starts the process, writes) and nowhere else. ENV: named by JAVA_TOOL_OPTIONS, _JAVA_OPTIONS,
     *  JDK_JAVA_OPTIONS or an @argfile one of them names, which any same-user program can arrange for a cfucli the user
     *  starts later; it wins when both occur. The two are told apart because they are read from different places: the
     *  command line from the process table (ProcessHandle, the OS's record of how the JVM was started, which the
     *  variables never appear in), the variables from the environment. RuntimeMXBean input arguments are not used: they
     *  list the options the variables supplied as well. */
    enum Source { NONE, COMMAND_LINE, ENV }

    /** What decides, replaceable by a test. */
    static volatile Supplier<Source> source = JvmAgents::actual;

    static Source actual() {
        var args = new ArrayList<>(split(ProcessHandle.current().info().commandLine().orElse("")));
        try {
            // the launcher's own record of the options it gave the JVM: on the runner the process table gave no command line for
            // the java process, and an agent named there went unseen. It lists what JAVA_TOOL_OPTIONS supplied too, which is why the
            // variables are looked at first in classify: a name in them is ENV however it was also reported.
            args.addAll(java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());
        } catch (Throwable e) {
            // no management module: the process table alone
        }
        return classify(args, System.getenv());
    }

    static Source classify(List<String> args, Map<String, String> env) {
        var vars = new ArrayList<String>();
        VARIABLES.forEach(k -> vars.addAll(split(env.getOrDefault(k, ""))));
        return bad(vars, 0) ? Source.ENV : bad(args, 0) ? Source.COMMAND_LINE : Source.NONE;
    }

    static boolean present() {
        return actual() != Source.NONE;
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

    /** {@code testVault}: the vault about to be opened (or made) carries the test mark. It excuses an agent only when every
     *  agent flag is on the command line (a person or a harness started this JVM that way); one from the environment is
     *  refused whatever the file says, because the file's mark can be written by anyone who can write the file. */
    static void refuse(boolean testVault) {
        var s = source.get();
        if (s == Source.NONE || (s == Source.COMMAND_LINE && testVault)) return;
        throw new IllegalStateException("this cfucli runs with a java agent" + (s == Source.ENV ? " named in the environment (JAVA_TOOL_OPTIONS or the like), which a test vault never excuses," : ",")
                + " which could read the vault: it is not unlocked here."
                + " Start cfucli without -javaagent, -agentlib, -agentpath, -Xrun, -Xdebug or JAVA_TOOL_OPTIONS naming one");
    }

    private JvmAgents() {}
}
