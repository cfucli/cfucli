package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.SelfJvm;

/** How everything else reaches a node. Starts one if none is running, because an agent should not
 *  have to know that a daemon exists. A call the node will not take without a lease comes back
 *  with code "passphrase" when no window can approve it; with a passphrase source set, the
 *  passphrase is asked once and the call made again with it. */
public final class NodeClient implements NodeLink {

    public static final Duration START_TIMEOUT = Duration.ofSeconds(45);
    /** How long a call may wait once the node says a human is being asked in the window. */
    public static final Duration APPROVAL_WAIT = Duration.ofMinutes(15);

    final String node;
    Passphrases passphrases;
    boolean force, window;
    String session, label;
    Consumer<String> onWaiting = w -> {};

    public NodeClient(String node) {
        this.node = node == null || node.isBlank() ? "default" : node;
    }

    public NodeClient passphrases(Passphrases p) {
        passphrases = p;
        return this;
    }

    /** Skip the window and ask the passphrase here: for a window that hangs or misbehaves. */
    public NodeClient forcePassphrase(boolean f) {
        force = f;
        return this;
    }

    /** This caller is a cfucli window: a passphrase it proves trusts its own process for its life. */
    public NodeClient asWindow() {
        window = true;
        return this;
    }

    /** Which session of the node the calls mean (id, pretty id or label), unless a call names one itself. */
    public NodeClient session(String s) {
        session = s == null || s.isBlank() ? null : s;
        return this;
    }

    /** The label a session this client starts gets ({@code --node work} on a node that holds many sessions). */
    public NodeClient label(String l) {
        label = l == null || l.isBlank() ? null : l;
        return this;
    }

    public NodeClient onWaiting(Consumer<String> c) {
        onWaiting = c;
        return this;
    }

    public String node() {
        return node;
    }

    public boolean running() {
        return NodeInfo.read(node).filter(NodeInfo::processAlive).isPresent();
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args) {
        return call(verb, args, Duration.ofMinutes(10));
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        var info = NodeInfo.read(node).filter(NodeInfo::processAlive)
                .orElseThrow(() -> new IllegalStateException("no node '" + node + "' is running"));
        if (info.older()) throw new NodeException("node '" + node + "' (pid " + info.pid() + ") runs an older cfucli that this one"
                + " cannot talk to: end that process, or close the older window, and run this again");
        if (session != null || label != null) {
            args = args == null ? new LinkedHashMap<>() : new LinkedHashMap<>(args);
            if (session != null) args.putIfAbsent("session", session);
            if (label != null) args.putIfAbsent("label", label);
        }
        var req = Wire.request(verb, args);
        var lease = req.putObject("lease");
        if (force) lease.put("force", true);
        if (window) lease.put("window", true);
        var res = NodeCall.exchange(info, req, timeout, onWaiting);
        if ("passphrase".equals(res.path("code").asText()) && passphrases != null) {
            var p = passphrases.ask(res.path("error").asText());
            if (p != null) {
                lease.put("passphrase", new String(p));
                Arrays.fill(p, '\0');
                res = NodeCall.exchange(info, req, timeout, onWaiting);
                lease.remove("passphrase");
            }
        }
        if (!res.path("ok").asBoolean(false)) throw refusal(res);
        return res.get("result");
    }

    static NodeException refusal(JsonNode res) {
        var error = res.path("error").asText("the node refused the request");
        var code = res.path("code").asText("");
        return new NodeException(code.equals("passphrase")
                ? "cfucli needs your approval: " + error + ". Run it in a terminal to type the passphrase,"
                  + " or open the cfucli window to approve it there."
                : error, code.isEmpty() ? null : code);
    }

    /** Launches a node in the background and waits for its file: {@code cfucli.exe node run} when jr started this
     *  process, so the node has the launcher's flags and its name; else java with the same flags. user.home goes
     *  along either way, so a node started from a test copy stays in its home (seen 2026-12-05). */
    public NodeClient ensureRunning(Path javaHome, Path jar) {
        if (running()) return this;
        var cmd = nodeCommand(javaHome, jar, node);
        try {
            var log = cfucli.relay.Home.subdir("run").resolve("node-" + node + ".log").toFile();
            SelfJvm.scrub(new ProcessBuilder(cmd)).redirectErrorStream(true).redirectOutput(log).start();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot start a node", e);
        }
        var deadline = Instant.now().plus(START_TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (running()) return this;
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("started a node but it never opened its endpoint - see "
                + cfucli.relay.Home.subdir("run").resolve("node-" + node + ".log"));
    }

    static List<String> nodeCommand(Path javaHome, Path jar, String node) {
        return SelfJvm.command(javaHome, jar, Node.class.getName(), List.of("node", "run", "--node", node), List.of("--node", node));
    }
}
