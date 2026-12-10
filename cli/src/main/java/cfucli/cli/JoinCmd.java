package cfucli.cli;

import module java.base;
import cfucli.relay.Invite;
import picocli.CommandLine.*;

@Command(name = "join", description = "Connect to a shared session, using the invite string or the id and password.")
public final class JoinCmd implements Callable<Integer> {

    @Mixin CommonOpts opts;

    @Option(names = "--hide-ip", negatable = true, description = "this connection only: use the relay alone, so the other end never learns this machine's address (--no-hide-ip: allow direct paths even when the settings hide)")
    Boolean hideIp;

    @Parameters(index = "0", description = "the invite string, or the session id if -p is given")
    String sessionId;

    /** No longer required: an invite carries the password, and demanding the flag anyway would
     *  mean the string a person was told to paste does not work when pasted. */
    @Option(names = {"-p", "--password"}, description = "the one-time password, when it was given separately")
    String password;

    @Option(names = "--record", description = "record both screens for the whole session, one video each side (see: cfucli record)")
    boolean record;

    @Option(names = "--record-title", description = "with --record: a title card at the start of both videos")
    String recordTitle;

    @Override
    public Integer call() {
        var id = sessionId;
        var pw = password;
        if (pw == null || pw.isBlank()) {
            var invited = Invite.parse(sessionId);
            if (invited.isEmpty()) {
                Out.err("cfucli: that is not an invite. Paste the whole string the other end copied,"
                        + " or give the id and -p <password>.");
                return Exits.USAGE;
            }
            id = invited.get().sessionId();
            pw = invited.get().password();
        }
        var args = new LinkedHashMap<String, Object>(Map.of("sessionId", id, "password", pw));
        if (hideIp != null) args.put("hideIp", hideIp);
        if (record) args.putAll(Recording.args(recordTitle));
        // with --record the person there is asked about the recording too, for up to 90 s more
        var r = Admission.await(opts, opts.client().call("join", args, Duration.ofSeconds(120 + (record ? 90 : 0))));
        if (opts.json) {
            Out.json(r);
            return 0;
        }
        var status = r.path("status");
        Out.line("Joined " + r.path("sessionId").asText() + " - " + status.path("detail").asText());
        Recording.say(r);
        if (status.hasNonNull("hostName")) {
            Out.line("Host " + status.path("hostName").asText() + " running " + status.path("shell").asText("a shell"));
        }
        return status.path("usable").asBoolean(false) ? 0 : 4;
    }
}
