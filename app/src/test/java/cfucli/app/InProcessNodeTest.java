package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.Settings;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The window's direct line to the node in its own process (PRP 001C). No window is started: the FX thread is only a
 *  thread of that name here. */
class InProcessNodeTest {

    static String home;
    static NodeServer server;
    static NodeService service;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("inproc-test").toString());
        service = new NodeService("ip", new Settings().lanDirect(false));
        server = NodeServer.start("ip", service, NodeInfo.APP);
    }

    @AfterAll
    static void stop() {
        server.close();
        System.setProperty("user.home", home);
    }

    @Test
    void refusesTheFxThread() throws Exception {
        var failure = new AtomicReference<Throwable>();
        var t = new Thread(() -> {
            try {
                new InProcessNode(service).call("ping", Map.of());
            } catch (Throwable e) {
                failure.set(e);
            }
        }, InProcessNode.FX_THREAD);
        t.start();
        t.join();
        assertInstanceOf(IllegalStateException.class, failure.get());
        assertEquals("ip", new InProcessNode(service).call("ping", Map.of()).path("node").asText(), "any other thread is fine");
    }

    @Test
    void sameAnswerAsThePipeForStatusAndPing() {
        var direct = new InProcessNode(service);
        var pipe = new NodeClient("ip");
        assertEquals(pipe.call("ping", Map.of()), direct.call("ping", Map.of()));
        var a = pipe.call("status", Map.of());
        var b = direct.call("status", Map.of());
        var keysA = new TreeSet<String>();
        var keysB = new TreeSet<String>();
        a.fieldNames().forEachRemaining(keysA::add);
        b.fieldNames().forEachRemaining(keysB::add);
        assertEquals(keysA, keysB, "the same shape of status");
        assertEquals(a.path("node"), b.path("node"));
    }

    @Test
    void theNodeFileSaysItIsTheApp() {
        assertTrue(NodeInfo.read("ip").orElseThrow().isApp());
    }

    /** The tripwire for the class: only the window builds an InProcessNode. */
    @Test
    void onlyTheWindowNamesInProcessNode() throws IOException {
        assertEquals(List.of("app/InProcessNode.java", "app/MainWindow.java"), callers("InProcessNode", false));
    }

    /** The property the review asked for: the node's dispatch (which skips NodeGate) is called, in all main sources, only by the
     *  pipe server after the gate, and by the window and approver code of the app itself. A new caller anywhere else fails here
     *  and has to be added to this list on purpose. */
    @Test
    void onlyTheseFilesCallDispatchWhichSkipsTheGate() throws IOException {
        assertEquals(List.of("app/CfuCliApp.java", "app/FxApprover.java", "app/HostWindow.java", "app/InProcessNode.java",
                "app/MainWindow.java", "app/UnlockDialog.java", "app/ViewerWindow.java", "node/NodeServer.java", "node/NodeService.java"),
                callers("dispatch(", true));
    }

    static List<String> callers(String needle, boolean allModules) throws IOException {
        var here = Path.of("").toAbsolutePath();
        var root = here.getFileName().toString().equals("app") ? here.getParent() : here;
        var users = new ArrayList<String>();
        for (var module : List.of("app", "node", "cli", "relay", "record", "video")) {
            var src = root.resolve(module).resolve("src/main/java");
            if (!Files.isDirectory(src)) continue;
            try (var files = Files.walk(src)) {
                files.filter(f -> f.toString().endsWith(".java")).forEach(f -> {
                    try {
                        if (Files.readString(f).contains(needle)) users.add(module + "/" + f.getFileName());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
        return users.stream().sorted().toList();
    }
}
