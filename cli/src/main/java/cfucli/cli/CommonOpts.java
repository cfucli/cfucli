package cfucli.cli;

import module java.base;
import cfucli.node.NodeClient;
import picocli.CommandLine.Option;

public final class CommonOpts {

    @Option(names = "--node", description = "which local node to talk to (default: ${DEFAULT-VALUE})")
    public String node = "default";

    @Option(names = "--session", description = "which session of the node a command means: its id, the id as read out, or its label"
            + " (needed only when the node holds more than one)")
    public String session;

    @Option(names = "--json", description = "print the node's answer as JSON")
    public boolean json;

    @Option(names = "--no-start", description = "fail instead of starting a node that is not running ('status' never starts one)")
    public boolean noStart;

    @Option(names = "--headless", description = "start a headless node, not the app, if none runs (also CFUCLI_HEADLESS=1; for a server)")
    public boolean headless;

    @Option(names = "--passphrase-stdin", description = "read any passphrase this command needs from stdin, one per line (for scripts)")
    public boolean stdin;

    @Option(names = "--ask-passphrase", description = "ask the passphrase here instead of the approval in the cfucli window"
            + " (for a window that does not appear or hangs; also CFUCLI_ASK_PASSPHRASE=1)")
    public boolean askPassphrase;

    /** On the mixin rather than on each command, so every verb answers -h with its own usage.
     *  The tool as a whole is explained by "cfucli guide". */
    @Option(names = {"-h", "--help"}, usageHelp = true, description = "usage for this verb; see 'cfucli guide' for the manual")
    public boolean help;

    public NodeClient client() {
        var c = existing();
        if (!c.running()) {
            if (noStart) throw new IllegalStateException("no node '" + node + "' is running, and --no-start was given");
            Self.ensureNode(c, headless);
        }
        return c;
    }

    /** The node's client, set up to ask the passphrase here when no window can approve the call. */
    public NodeClient existing() {
        // One process holds many sessions: no node named X runs, but the home's node does - then X is a session label there.
        var target = node;
        String asLabel = null;
        if (!"default".equals(node) && !new NodeClient(node).running() && new NodeClient("default").running()) {
            target = "default";
            asLabel = node;
        }
        Passphrase.node = target;
        var forced = askPassphrase || "1".equals(System.getenv("CFUCLI_ASK_PASSPHRASE"));
        return new NodeClient(target)
                .session(session != null ? session : asLabel)
                .label(asLabel)
                .forcePassphrase(forced)
                .passphrases(why -> {
                    // asked for (--ask-passphrase): no reason to give; otherwise said as what happens, not as an error
                    if (!forced) Out.err("cfucli: " + why + ", so the passphrase is asked here.");
                    return Passphrase.ask("Passphrase (lets this terminal use cfucli for a while): ", stdin);
                })
                .onWaiting(w -> Out.err("cfucli: waiting for " + w + " (F2 there approves). If no window appears,"
                        + " stop this and run it again with --ask-passphrase."));
    }
}
