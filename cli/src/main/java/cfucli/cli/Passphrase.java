package cfucli.cli;

import module java.base;

/** Asks the passphrase without echo, so a viewer watching the screen never sees it; or reads it
 *  from stdin, one per line, for scripts and tests. Null when there is nothing to ask on. */
final class Passphrase {

    /** The first passphrase read from stdin: a command that needs the passphrase twice (once for the call, once for the
     *  lease the terminal earns) is given the same one, since a pipe holds just one line. */
    static char[] held;

    /** The node whose vault this passphrase is for, set by CommonOpts. */
    static String node = "default";
    private static boolean guarded;

    /** Before anything is asked or read (also from stdin): the node says whether its vault would be refused in its JVM (a java
     *  agent, review H1/M1), and whether an agent is there at all, so a person is told before typing and a script before piping. */
    static void guard() {
        guard(() -> {
            var c = new cfucli.node.NodeClient(node);
            return c.running() ? c.call("vault", Map.of(), Duration.ofSeconds(5)) : null;
        });
    }

    /** {@code status}: the node's vault status, or null when no node runs; a call that fails is a refusal (nothing is asked). */
    static void guard(Supplier<com.fasterxml.jackson.databind.JsonNode> status) {
        var own = cfucli.node.AgentRefusal.ownEnvRefusal();
        if (own != null) throw new IllegalStateException(own);
        var here = cfucli.node.AgentRefusal.warning();
        com.fasterxml.jackson.databind.JsonNode st = null;
        try {
            st = status.get();
        } catch (RuntimeException e) {
            throw new IllegalStateException("the node did not say whether it would take a passphrase (" + e.getMessage() + "): nothing is asked");
        }
        if (st != null && st.hasNonNull("refused")) throw new IllegalStateException(st.path("refused").asText());
        var there = st != null && st.hasNonNull("agent") ? st.path("agent").asText() : null;
        if (there != null) Out.err("cfucli: warning: " + there);
        if (here != null && !here.equals(there)) Out.err("cfucli: warning: " + here);
    }

    static char[] ask(String prompt, boolean stdin) {
        if (!guarded) guard();
        guarded = false;
        if (stdin) {
            try {
                var line = cfucli.relay.PipedText.line(System.in);
                if (line == null) return held == null ? null : held.clone();
                var got = line.toCharArray();
                if (held == null) held = got.clone();
                return got;
            } catch (IOException e) {
                return null;
            }
        }
        var c = System.console();
        if (c == null) {
            Out.err("cfucli: no console to ask the passphrase on; use --passphrase-stdin.");
            return null;
        }
        return c.readPassword(prompt);
    }

    /** A new one, asked twice on a console (once from stdin). Null when absent or the two differ. */
    static char[] askNew(String prompt, boolean stdin) {
        var p = ask(prompt, stdin);
        if (p == null || stdin) return p;
        guarded = true;
        var again = ask("Again: ", false);
        if (again != null && Arrays.equals(p, again)) return p;
        Out.err("cfucli: the two passphrases differ; nothing changed.");
        return null;
    }

    private Passphrase() {}
}
