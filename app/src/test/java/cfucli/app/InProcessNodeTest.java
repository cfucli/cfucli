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

    /** No remote path reaches InProcessNode: nothing in the node module (which the pipe, the cli and every verb live in)
     *  names it, and in the app only the window builds one. */
    @Test
    void onlyTheWindowBuildsOne() throws IOException {
        var here = Path.of("").toAbsolutePath();
        var root = here.getFileName().toString().equals("app") ? here.getParent() : here;
        var users = new ArrayList<String>();
        for (var module : List.of("app", "node", "cli", "relay", "record", "video")) {
            var src = root.resolve(module).resolve("src/main/java");
            if (!Files.isDirectory(src)) continue;
            try (var files = Files.walk(src)) {
                files.filter(f -> f.toString().endsWith(".java")).forEach(f -> {
                    try {
                        if (Files.readString(f).contains("InProcessNode")) users.add(module + "/" + f.getFileName());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
        assertEquals(List.of("app/InProcessNode.java", "app/MainWindow.java"), users.stream().sorted().toList());
    }
}
