package cfucli.cli;

import module java.base;
import picocli.CommandLine.*;

/** Connect to a contact without a code: knocks on their machine and joins when they let you in. */
@Command(name = "connect", description = "Connect to a contact by name, without a code (needs: cfucli unlock, on both machines).")
public final class ConnectCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Parameters(index = "0", description = "the contact's name (cfucli contact list)")
    String name;

    @Option(names = "--hide-ip", negatable = true, description = "this connection only: relay alone (--no-hide-ip: allow direct paths); default: the contact's setting, then the global one")
    Boolean hideIp;

    @Option(names = "--wait", description = "seconds to wait for them to let you in (default: ${DEFAULT-VALUE})")
    int waitSeconds = 120;

    @Option(names = "--record", description = "record both screens for the whole session, one video each side (see: cfucli record)")
    boolean record;

    @Option(names = "--record-title", description = "with --record: a title card at the start of both videos")
    String recordTitle;

    @Override
    public Integer call() {
        var args = new LinkedHashMap<String, Object>(Map.of("name", name, "waitMs", waitSeconds * 1000L));
        if (hideIp != null) args.put("hideIp", hideIp);
        if (record) args.putAll(Recording.args(recordTitle));
        Out.err("Knocking on " + name + "...");
        // with --record the person there is asked about the recording too, for up to 90 s more
        var r = Admission.await(opts, opts.client().call("connect", args, Duration.ofSeconds(waitSeconds + 60 + (record ? 90 : 0))));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        var status = r.path("status");
        Out.line("Connected to " + name + ": session " + r.path("sessionId").asText() + " over " + r.path("transport").asText()
                + " - " + status.path("detail").asText());
        Recording.say(r);
        return status.path("usable").asBoolean(false) ? 0 : 4;
    }
}
