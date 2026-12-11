package cfucli.cli;

import module java.base;
import cfucli.node.NodeClient;
import cfucli.node.NodeInfo;
import picocli.CommandLine.*;

@Command(name = "node", description = "Start or stop the resident half by hand.",
        subcommands = {NodeStartCmd.class, NodeStopCmd.class, NodeRunCmd.class})
public final class NodeCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var info = NodeInfo.read(opts.node);
        if (info.isEmpty() || !info.get().processAlive()) {
            Out.line("node '" + opts.node + "' is not running");
            return 5;
        }
        Out.line("node '" + opts.node + "' on 127.0.0.1:" + info.get().port() + "  pid " + info.get().pid());
        return 0;
    }
}

@Command(name = "start", description = "Start a node without starting a session.")
final class NodeStartCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var c = new NodeClient(opts.node);
        if (c.running()) {
            Out.line("node '" + opts.node + "' is already running");
            return 0;
        }
        Self.ensureNode(c, opts.headless);
        Out.line("node '" + opts.node + "' started on port " + NodeInfo.read(opts.node).orElseThrow().port());
        return 0;
    }
}

/** The node itself, in this process: what "node start" (and any verb that needs a node) runs in the background
 *  through cfucli.exe, so the node carries the exe's name and flags. Hidden: nobody types it. */
@Command(name = "run", hidden = true, description = "Run a node in this process, in the foreground.")
final class NodeRunCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        cfucli.node.Node.main(new String[] {"--node", opts.node});
        return 0;
    }
}

@Command(name = "stop", description = "Stop a node, ending any session it holds. The node of the cfucli app is the app itself: stopping it closes the app and all its windows.")
final class NodeStopCmd implements Callable<Integer> {

    /** The node of the app is the app: stopping it ends the whole app, its windows and every session (review I4). */
    static String notice(String node, boolean app) {
        return app ? "node '" + node + "' is the cfucli app: it is closing, with its windows and every session"
                   : "node '" + node + "' stopping";
    }

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var c = opts.existing();
        if (!c.running()) {
            Out.line("node '" + opts.node + "' is not running");
            return 0;
        }
        var app = cfucli.node.NodeInfo.read(opts.node).filter(cfucli.node.NodeInfo::isApp).isPresent();
        c.call("shutdown", Map.of());
        Out.line(notice(opts.node, app));
        return 0;
    }
}
