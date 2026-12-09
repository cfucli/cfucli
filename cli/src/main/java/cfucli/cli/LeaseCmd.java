package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import picocli.CommandLine.*;

/** Gets a lease now rather than at the first command that needs one: approved in the cfucli
 *  window, or with the passphrase when no window is open (--ask-passphrase skips the window). A
 *  script runs this once with --passphrase-stdin, and every command after it is covered. */
@Command(name = "lease", description = "Get approval now for this terminal or agent to use cfucli, then list what is approved.")
public final class LeaseCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = opts.client().call("lease", Map.of(), Duration.ofMinutes(1));
        if (opts.json) Out.json(r);
        else LeasesCmd.print(r);
        return 0;
    }
}

@Command(name = "leases", description = "What this node has let in: each lease, what it reaches and when it ends, and trusted windows.")
final class LeasesCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--revoke", paramLabel = "ID", description = "end one lease")
    String revoke;

    @Option(names = "--clear", description = "end every lease and window trust: everything asks again")
    boolean clear;

    @Override
    public Integer call() {
        var args = clear ? Map.<String, Object>of("do", "clear")
                : revoke != null ? Map.<String, Object>of("do", "revoke", "id", revoke) : Map.<String, Object>of("do", "list");
        var r = opts.client().call("leases", args, Duration.ofMinutes(1));
        if (opts.json) Out.json(r);
        else print(r);
        return 0;
    }

    static void print(JsonNode r) {
        Out.line(r.path("approver").asBoolean() ? "approvals: in the cfucli window" : "approvals: no window open; the passphrase is asked in the terminal");
        if (r.path("leases").isEmpty() && r.path("windows").isEmpty()) Out.line("nothing is approved");
        for (var l : r.path("leases"))
            Out.line(l.path("id").asText().substring(0, 8) + "  " + l.path("tier").asText().toLowerCase() + "  until "
                    + l.path("expiresAt").asText() + "  anchored at " + l.path("anchor").asText() + " (" + l.path("anchorPid").asLong()
                    + ")  for " + l.path("client").asText() + "  [" + l.path("detail").asText() + "]"
                    + (l.hasNonNull("node") ? "  (given by node " + l.path("node").asText() + ")" : ""));
        for (var w : r.path("windows"))
            Out.line("window  pid " + w.path("pid").asLong() + "  " + w.path("image").asText() + "  (trusted while it runs)");
    }
}
