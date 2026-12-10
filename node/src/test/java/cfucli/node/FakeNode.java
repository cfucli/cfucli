package cfucli.node;

import module java.base;
import leasegate.core.win.NamedPipeServer;

/** Another process of the user that rewrites a node file to name itself and serves a pipe of its own (re-audit 2,
 *  R2-2), for NodePeerTest: prints "ready", then "got " and the first frame anyone sends it. Windows. */
public final class FakeNode {

    public static void main(String[] args) {
        var endpoint = "cfucli-fake-" + NodeEndpoint.tag();
        var pipe = new NamedPipeServer(endpoint);
        new NodeInfo(args[0], 0, ProcessHandle.current().pid(), System.currentTimeMillis(), endpoint, NodeInfo.ownStart()).write();
        System.out.println("ready");
        System.out.flush();
        try (var io = pipe.accept().io()) {
            System.out.println("got " + io.readFrame());
        }
        System.exit(0);
    }

    private FakeNode() {}
}
