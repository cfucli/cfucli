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
                : shortDir(runtimeBase()).resolve(node + ".sock").toString();
    }

    /** A home too deep for a socket path (about 100 bytes) puts the socket in the user's own runtime folder when the
     *  system gives one ($XDG_RUNTIME_DIR, private to this user), else in /tmp. */
    static Path runtimeBase() {
        var xdg = System.getenv("XDG_RUNTIME_DIR");
        return xdg != null && !xdg.isBlank() && Path.of(xdg).isAbsolute() ? Path.of(xdg) : Path.of("/tmp");
    }

    /** In a shared folder another user could have made ours first: a link, or a folder that is not this user's, is
     *  refused rather than used (audit L6). */
    static Path shortDir(Path base) {
        var dir = base.resolve("cfucli-" + tag());
        if (Files.isSymbolicLink(dir)) throw new IllegalStateException(dir + " is a link, not a folder of this user: remove it");
        try {
            if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS)
                    && !Files.getOwner(dir, LinkOption.NOFOLLOW_LINKS).getName().equals(System.getProperty("user.name")))
                throw new IllegalStateException(dir + " belongs to another user: remove it, or set XDG_RUNTIME_DIR");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return dir;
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
