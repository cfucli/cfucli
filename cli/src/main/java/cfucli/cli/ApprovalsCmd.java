package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Who may connect to this machine without someone pressing yes: leases and standing approvals. */
@Command(name = "approvals", description = "Contacts who may connect without being asked each time.",
        subcommands = {ApprovalsGrantCmd.class, ApprovalsExtendCmd.class, ApprovalsRevokeCmd.class})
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
            Out.line("None: every contact is asked each time. cfucli approvals grant <contact> [--for 8h]  (4 hours when no time is given)");
            return 0;
        }
        for (var a : r.path("approvals")) {
            Out.line(Out.pad(a.path("name").asText(), 24) + ((a.path("expired").asBoolean() ? "expired " : "until ") + a.path("until").asText()
                    + (a.path("nudge").asBoolean() ? "  (nearly over: cfucli approvals extend)" : "")));
        }
        return 0;
    }
}

@Command(name = "grant", description = "Let a contact in without asking: for a while: --for 1h, 4h, 8h, 1d, 2d, 1w, 30d, or longer up to 365d; 4 hours when no time is given.")
final class ApprovalsGrantCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0", description = "the contact") String name;
    @Option(names = "--for", description = "a lease: 30m, 8h, 7d, 2w") String lease;
    @Option(names = "--standing", description = "365 days, the longest a lease can be (not the default)") boolean standing;

    @Override
    public Integer call() {
        if (lease != null && standing) {
            Out.err("cfucli: give --for <time> or --standing, not both.");
            return Exits.USAGE;
        }
        var a = new LinkedHashMap<String, Object>(Map.of("do", "grant", "name", name, "standing", standing));
        if (lease != null) a.put("lease", lease);
        return ContactCmd.change(opts, "approvals", a, name + " may connect without asking " + (standing ? "for 365 days." : lease == null ? "for 4 hours." : "for " + lease + " (at most 365 days)."));
    }
}

@Command(name = "revoke", description = "Take an approval back: the contact is asked again next time.")
final class ApprovalsRevokeCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0") String name;

    @Override
    public Integer call() {
        return ContactCmd.change(opts, "approvals", Map.of("do", "revoke", "name", name), "Revoked " + name + ".");
    }
}

@Command(name = "extend", description = "Renew a lease for its own length, or for the time given (at most 365 days).")
final class ApprovalsExtendCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;
    @Parameters(index = "0", description = "the contact") String name;
    @Option(names = "--for", description = "30m, 8h, 7d, 2w; default: the lease own length") String lease;

    @Override
    public Integer call() {
        var a = new LinkedHashMap<String, Object>(Map.of("do", "extend", "name", name));
        if (lease != null) a.put("lease", lease);
        return ContactCmd.change(opts, "approvals", a, "Extended " + name + ".");
    }
}
