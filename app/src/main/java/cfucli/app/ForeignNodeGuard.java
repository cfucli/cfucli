package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.NodeException;
import cfucli.node.NodeInfo;
import cfucli.node.NodeLink;

/** Review N3: the window sends the passphrase only to a node it can recognise. A node of this home that is not the app's own
 *  (another process held the name, or held home.lock and left a node file of its own) is typed into only when its program
 *  lives in the same folder as this one, or the person said by hand that it is theirs. Any program of the same user can write
 *  a node file and serve the pipe, and the pipe check proves only that the server is the process the file names. This raises
 *  the bar (a program from elsewhere is refused); a program started from inside the install is not told apart. */
final class ForeignNodeGuard implements NodeLink {

    /** Processes the person accepted, by hand, as a node to type into. */
    static final Set<Long> ACCEPTED = ConcurrentHashMap.newKeySet();

    final String node;
    final NodeLink inner;

    ForeignNodeGuard(String node, NodeLink inner) {
        this.node = node;
        this.inner = inner;
    }

    /** Same folder as {@code own}, or accepted by hand. */
    static boolean recognised(Optional<String> image, Optional<String> own, long pid) {
        if (ACCEPTED.contains(pid)) return true;
        if (image.isEmpty() || own.isEmpty()) return false;
        var a = Path.of(image.get()).toAbsolutePath().normalize().getParent();
        var b = Path.of(own.get()).toAbsolutePath().normalize().getParent();
        return a != null && a.equals(b);
    }

    static boolean recognised(NodeInfo held) {
        var image = ProcessHandle.of(held.pid()).flatMap(p -> p.info().command());
        return recognised(image, ProcessHandle.current().info().command(), held.pid());
    }

    static boolean carriesPassphrase(Map<String, Object> args) {
        return args != null && args.get("passphrase") instanceof String s && !s.isEmpty();
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        if (carriesPassphrase(args)) {
            var info = NodeInfo.read(node);
            if (info.isEmpty() || !recognised(info.get()))
                throw new NodeException("The passphrase was not sent: node '" + node + "' is run by "
                        + info.map(AppNode::describe).orElse("a program that cannot be identified").replace("\n", ", ")
                        + ", which is not part of this cfucli. Stop it, or open this window again and choose to take over.", "passphrase");
        }
        return inner.call(verb, args, timeout);
    }
}
