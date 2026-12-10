package cfucli.node;

import module java.base;
import cfucli.relay.Home;
import leasegate.core.access.AncestryNode;

/** Every approval the node asked a window for, one line each in run/approvals.log (0.8.8: a refusal nobody could
 *  explain left no trace): when, what was asked for, the caller's chain by program name and pid, the row the window
 *  chose, the anchor the node granted, for how long, and the reason of a refusal. Nothing secret: no arguments, no
 *  passphrase, no session password. The file starts over at 1 MB. */
final class ApprovalLog {

    static final long MAX = 1 << 20;

    static String chain(List<AncestryNode> chain) {
        return String.join(" < ", chain.stream().map(n -> n.imageName() + ":" + n.pid()).toList());
    }

    static String node(AncestryNode n) {
        return n == null ? "-" : n.imageName() + ":" + n.pid();
    }

    static String node(long pid, String imagePath) {
        return imagePath.replaceAll(".*[\\\\/]", "") + ":" + pid;
    }

    static synchronized void line(String text) {
        var row = Instant.now().truncatedTo(ChronoUnit.SECONDS) + " " + text;
        System.err.println("[approval] " + row);
        try {
            var f = Home.subdir("run").resolve("approvals.log");
            if (Files.exists(f) && Files.size(f) > MAX) Files.delete(f);
            Files.writeString(f, row + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private ApprovalLog() {}
}
