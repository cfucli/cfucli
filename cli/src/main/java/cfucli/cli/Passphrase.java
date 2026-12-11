package cfucli.cli;

import module java.base;

/** Asks the passphrase without echo, so a viewer watching the screen never sees it; or reads it
 *  from stdin, one per line, for scripts and tests. Null when there is nothing to ask on. */
final class Passphrase {

    /** The first passphrase read from stdin: a command that needs the passphrase twice (once for the call, once for the
     *  lease the terminal earns) is given the same one, since a pipe holds just one line. */
    static char[] held;

    static char[] ask(String prompt, boolean stdin) {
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
        var again = ask("Again: ", false);
        if (again != null && Arrays.equals(p, again)) return p;
        Out.err("cfucli: the two passphrases differ; nothing changed.");
        return null;
    }

    private Passphrase() {}
}
