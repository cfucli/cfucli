package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import cfucli.node.*;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static cfucli.app.ApprovalWindowHeadlessTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** The whole way, with nobody at the machine: a real node in a scratch home, this test process as
 *  the main window (it proves the passphrase once, then keeps the approver link open), and a caller
 *  in its own process. The caller is told it waits, leasegate's window opens here, F2 answers it,
 *  and the caller's call goes through. A process the node does not trust cannot become approver. */
class ApproverLinkHeadlessTest {

    static final String NODE = "link-e2e";
    static String home, scratch;
    static NodeServer server;

    @BeforeAll
    static void begin() throws Exception {
        ApprovalWindowHeadlessTest.start();
        home = System.getProperty("user.home");
        scratch = Files.createTempDirectory("link-e2e").toString();
        System.setProperty("user.home", scratch);
        Vault.create(PASS.toCharArray());
        server = NodeServer.start(NODE, new NodeService(NODE, new Settings().lanDirect(false)));
        new NodeClient(NODE).asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
    }

    @AfterEach
    void away() {
        CfuPresence.GATE.presence().end("test over");
    }

    @AfterAll
    static void end() {
        server.close();
        System.setProperty("user.home", home);
    }

    static Process caller(String... args) throws IOException {
        var cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + scratch, "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                CallFromAnotherProcess.class.getName(), NODE));
        cmd.addAll(List.of(args));
        return new ProcessBuilder(cmd).redirectErrorStream(true).start();
    }

    static String output(Process p) throws Exception {
        assertTrue(p.waitFor(3, TimeUnit.MINUTES), "the caller finished");
        return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void anUntrustedProcessCannotBecomeTheApprover() throws Exception {
        var out = output(caller("approver"));
        assertTrue(out.contains("only a cfucli window"), out);
    }

    @Test
    void theCallerWaitsAndTheWindowHereApprovesIt() throws Exception {
        var link = new ApproverLink(() -> NODE);
        link.start();
        for (var i = 0; i < 50 && !link.connected(); i++) Thread.sleep(100);
        assertTrue(link.connected(), "the trusted window holds the approver link");
        var p = caller("call", "lease");
        var w = window("CFUCLI:");
        present();
        Thread.sleep(2600);
        secret(w.getScene().getRoot()).ifPresent(f -> {
            try {
                onFx(() -> {
                    f.setText(PASS);
                    return null;
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        press(w, KeyCode.F2);
        var out = output(p);
        assertTrue(out.contains("WAITING"), out);
        assertTrue(out.contains("OK "), out);
    }
}
