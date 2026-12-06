package cfucli.node;

import module java.base;
import cfucli.relay.Home;
import leasegate.core.ConsumerServer;
import leasegate.core.posix.UnixSocketServer;
import leasegate.core.win.NamedPipeServer;
import leasegate.transport.LeasePlatform;
import leasegate.transport.Links;
import leasegate.transport.posix.SocketClient;
import leasegate.transport.win.PipeClient;

/** Where a node listens: a named pipe only this Windows user may open, or a Unix socket in a
 *  folder only this user may enter. Either way the kernel names whoever connects. The name carries
 *  a hash of the user and the home folder, so a test copy with its own home never meets the real
 *  node, and two users' nodes never share a name. */
public final class NodeEndpoint {

    static final boolean LINUX = System.getProperty("os.name", "").toLowerCase().contains("linux");

    public static String of(String node) {
        if (LeasePlatform.WINDOWS) return "cfucli-" + node + "-" + tag();
        var p = Home.subdir("run").resolve("node-" + node + ".sock");
        return p.toString().getBytes(StandardCharsets.UTF_8).length < 100 ? p.toString()
                : Path.of("/tmp", "cfucli-" + tag(), node + ".sock").toString();
    }

    static String tag() {
        try {
            var who = System.getProperty("user.name", "") + "\0" + Home.dir().toAbsolutePath();
            var d = MessageDigest.getInstance("SHA-256").digest(who.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 5);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static ConsumerServer serve(String endpoint) {
        if (LeasePlatform.WINDOWS) return new NamedPipeServer(endpoint);
        return LINUX ? new LinuxSocketServer(Path.of(endpoint)) : new UnixSocketServer(Path.of(endpoint));
    }

    /** The node the node file names, checked to be that process before anything is sent (NodePeer). */
    public static Links.Duplex connect(NodeInfo info) {
        return NodePeer.connect(info);
    }

    /** Unchecked: only for a node waking its own accept thread, which sends nothing but "{}". */
    static Links.Duplex connectUnchecked(String endpoint) {
        return LeasePlatform.WINDOWS ? PipeClient.open(CfuRules.PRODUCT, endpoint)
                : SocketClient.open(CfuRules.PRODUCT, Path.of(endpoint));
    }

    private NodeEndpoint() {}
}
