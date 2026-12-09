package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** How everything else reaches a node. Starts one if none is running, because an agent should not
 *  have to know that a daemon exists. A call the node will not take without a lease comes back
 *  with code "passphrase" when no window can approve it; with a passphrase source set, the
 *  passphrase is asked once and the call made again with it. */
public final class NodeClient {

    public static final Duration START_TIMEOUT = Duration.ofSeconds(45);
    /** How long a call may wait once the node says a human is being asked in the window. */
    public static final Duration APPROVAL_WAIT = Duration.ofMinutes(15);

    final String node;
    Passphrases passphrases;
    boolean force, window;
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

    public JsonNode call(String verb, Map<String, Object> args) {
        return call(verb, args, Duration.ofMinutes(10));
    }

    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        var info = NodeInfo.read(node).filter(NodeInfo::processAlive)
                .orElseThrow(() -> new IllegalStateException("no node '" + node + "' is running"));
        if (info.older()) throw new NodeException("node '" + node + "' (pid " + info.pid() + ") runs an older cfucli that this one"
                + " cannot talk to: end that process, or close the older window, and run this again");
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

    /** Launches a node in the background and waits for its file. */
    public NodeClient ensureRunning(Path javaHome, Path jar) {
        if (running()) return this;
        var cmd = nodeCommand(javaHome, jar, node);
        try {
            var log = cfucli.relay.Home.subdir("run").resolve("node-" + node + ".log").toFile();
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log).start();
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

    /** user.home goes along, so a node started from a test copy with its own home stays in it instead of opening the
     *  real one (seen 2026-12-05); so do the flags that keep the attach API off a process holding the vault (H3). */
    static List<String> nodeCommand(Path javaHome, Path jar, String node) {
        var java = (javaHome == null ? Paths.get(System.getProperty("java.home")) : javaHome)
                .resolve("bin").resolve(cfucli.relay.Platform.javaExecutable(false));
        var cmd = new ArrayList<String>(List.of(java.toString(), "-Duser.home=" + System.getProperty("user.home")));
        cmd.addAll(cfucli.relay.Platform.JVM_HARDENING);
        cmd.addAll(List.of("--enable-native-access=ALL-UNNAMED", "-cp", jar.toString(), "cfucli.node.Node", "--node", node));
        return cmd;
    }
}
