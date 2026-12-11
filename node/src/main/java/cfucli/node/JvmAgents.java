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

    private static volatile Source cached;

    /** Decided once: the command line and the environment of a JVM do not change while it runs. */
    static Source actual() {
        var c = cached;
        if (c == null) cached = c = compute();
        return c;
    }

    static Source compute() {
        var args = new ArrayList<>(jvmOptions(split(ProcessHandle.current().info().commandLine().orElse(""))));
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

    /** The only thing cfucli lets the three variables carry: a home for a test or scratch copy. Anything else in them (an agent, a
     *  {@code -XX:VMOptionsFile}, {@code --patch-module}, {@code -Xbootclasspath/a}, {@code -Djava.system.class.loader}, ...) can load
     *  code into the JVM, and cfucli never needs them (it removes them from every JVM it starts), so it is an allow-list. */
    static final java.util.regex.Pattern HOME_ONLY = java.util.regex.Pattern.compile("(?:\\s*-Duser\\.home=(?:\"[^\"]*\"|'[^']*'|\\S+))*\\s*");

    /** The first of the three variables that holds anything but home options, or null. */
    static String envOffender(Map<String, String> env) {
        for (var k : VARIABLES) {
            var v = env.get(k);
            if (v != null && !v.isBlank() && !HOME_ONLY.matcher(v).matches()) return k;
        }
        return null;
    }

    /** On the command line: an @argfile or an options file the JVM reads (its own parser, not ours): unknown, so treated like an agent. */
    static boolean unknownOnCommandLine(List<String> args) {
        return args.stream().anyMatch(t -> (t.startsWith("@") && t.length() > 1) || t.contains("-XX:VMOptionsFile") || t.contains("-XX:Flags="));
    }

    /** Options that take their value as the next word. */
    static final Set<String> WITH_VALUE = Set.of("-cp", "-classpath", "--class-path", "-p", "--module-path", "--upgrade-module-path", "--add-modules",
            "--add-opens", "--add-exports", "--add-reads", "--patch-module", "--limit-modules", "--source");

    /** Only the JVM's own options out of a process-table command line, which also carries the program's arguments (a contact or a
     *  file named @alice is the program's, not an @argfile): everything between the java executable and the main class, or the
     *  jar after -jar. A command line with no java executable (the jr exe, which bakes its options in) has none to look at. */
    static List<String> jvmOptions(List<String> cmd) {
        var exe = java.util.regex.Pattern.compile("(?i).*[\\\\/]?javaw?(\\.exe)?$");
        var i = 0;
        while (i < cmd.size() && !exe.matcher(cmd.get(i)).matches()) i++;
        var out = new ArrayList<String>();
        for (i++; i < cmd.size(); i++) {
            var t = cmd.get(i);
            if (!t.startsWith("-") && !t.startsWith("@")) break;
            out.add(t);
            if (t.equals("-jar") || t.equals("-m") || t.equals("--module")) break;
            if (WITH_VALUE.contains(t) && i + 1 < cmd.size()) out.add(cmd.get(++i));
        }
        return out;
    }

    static Source classify(List<String> args, Map<String, String> env) {
        return envOffender(env) != null ? Source.ENV : bad(args, 0) || unknownOnCommandLine(args) ? Source.COMMAND_LINE : Source.NONE;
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
        if (s == Source.ENV) {
            var k = Objects.requireNonNullElse(envOffender(System.getenv()), "JAVA_TOOL_OPTIONS");
            throw new IllegalStateException("the environment variable " + k + " holds JVM options, which can load code into cfucli (an agent among them) and could read the vault: it is not unlocked here, and a test vault does not excuse it."
                    + " cfucli never needs it: remove it (unset " + k + ") and start cfucli again");
        }
        throw new IllegalStateException("this cfucli runs with a java agent (or JVM options read from a file), which could read the vault: it is not unlocked here."
                + " Start cfucli without -javaagent, -agentlib, -agentpath, -Xrun, -Xdebug, an @argfile or -XX:VMOptionsFile");
    }

    private JvmAgents() {}
}
