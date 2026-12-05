package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Who may connect to this machine without someone pressing yes: leases and standing approvals. */
@Command(name = "approvals", description = "Contacts who may connect without being asked each time.",
        subcommands = {ApprovalsGrantCmd.class, ApprovalsRevokeCmd.class})
public final class ApprovalsCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Override
    public Integer call() {
        var r = opts.client().call("approvals", Map.of("do", "list"), Duration.ofSeconds(10));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        if (!r.path("approvals").elements().hasNext()) {
            Out.line("None: every contact is asked each time. cfucli approvals grant <contact> --for 8h | --standing");
            return 0;
        }
        for (var a : r.path("approvals")) {
            Out.line(Out.pad(a.path("name").asText(), 24) + (a.path("until").isNull() ? "standing, until revoked"
                    : (a.path("expired").asBoolean() ? "expired " : "until ") + a.path("until").asText()));
        }
        return 0;
    }
}

@Command(name = "grant", description = "Let a contact in without asking: for a while (--for 8h) or until revoked (--standing).")
final class ApprovalsGrantCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0", description = "the contact") String name;
    @Option(names = "--for", description = "a lease: 30m, 8h, 7d, 2w") String lease;
    @Option(names = "--standing", description = "until revoked") boolean standing;
    @Option(names = "--passphrase-stdin", description = "read the passphrase from stdin") boolean stdin;

    @Override
    public Integer call() {
        if ((lease == null) == !standing) {
            Out.err("cfucli: give exactly one of --for <time> or --standing.");
            return Exits.USAGE;
        }
        var a = new LinkedHashMap<String, Object>(Map.of("do", "grant", "name", name, "standing", standing));
        if (lease != null) a.put("lease", lease);
        return ContactCmd.change(opts, stdin, "approvals", a, name + " may connect without asking " + (standing ? "until revoked." : "for " + lease + "."));
    }
}

@Command(name = "revoke", description = "Take an approval back: the contact is asked again next time.")
final class ApprovalsRevokeCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;
    @Option(names = "--passphrase-stdin", description = "read the passphrase from stdin") boolean stdin;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, stdin, "approvals", Map.of("do", "revoke", "name", name), "Revoked " + name + ".");
    }
}
