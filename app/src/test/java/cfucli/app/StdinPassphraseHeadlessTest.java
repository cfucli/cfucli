package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static cfucli.app.ApprovalWindowHeadlessTest.*;
import static cfucli.app.MainWindowHeadlessTest.j;
import static cfucli.app.MainWindowHeadlessTest.texts;
import static org.junit.jupiter.api.Assertions.*;

/** A window restarted by a script over a node the script unlocked from outside (PRP 000W): given the
 *  passphrase on stdin, the window lets itself in without its passphrase screen waiting for anyone,
 *  and the node then trusts it as the approver; a wrong one leaves the screen asking as before. */
class StdinPassphraseHeadlessTest {

    static String home;
    static NodeServer node;

    @BeforeAll
    static void begin() throws Exception {
        ApprovalWindowHeadlessTest.start();
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("stdin-window").toString());
        Vault.create(PASS.toCharArray());
        node = NodeServer.start("default", new NodeService("default", new Settings().lanDirect(false)));
        new NodeClient("default").passphrases(why -> PASS.toCharArray()).call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
    }

    @AfterAll
    static void end() {
        node.close();
        System.setProperty("user.home", home);
    }

    static boolean trusted() {
        return new NodeClient("default").call("vault", Map.of(), Duration.ofSeconds(10)).path("trusted").asBoolean();
    }

    static MainWindow over(String passphrase) throws Exception {
        new NodeClient("default").passphrases(why -> PASS.toCharArray()).call("leases", Map.of("do", "clear"), Duration.ofSeconds(30));
        assertFalse(trusted(), "unlocked from outside: this window is not trusted yet");
        StdinPassphrase.read(new ByteArrayInputStream((passphrase + "\n").getBytes(StandardCharsets.UTF_8)));
        return onFx(() -> {
            var w = new MainWindow();
            w.snap = new MainWindow.Snapshot(List.of(), "default", j("{}"), null, null, null, null, null, null,
                    j("{\"exists\":true,\"unlocked\":true,\"trusted\":false}"), null);
            w.render();
            return w;
        });
    }

    @Test
    void theWindowLetsItselfInWithThePassphraseFromStdin() throws Exception {
        over(PASS);
        for (var i = 0; i < 100 && !trusted(); i++) Thread.sleep(100);
        assertTrue(trusted(), "the node trusts the window that proved the passphrase it was given");
        assertTrue(StdinPassphrase.take().isEmpty(), "used once");
    }

    @Test
    void aWrongOneLeavesTheScreenAsking() throws Exception {
        var w = over("wrong horse");
        var said = "";
        for (var i = 0; i < 100 && !said.contains("not right"); i++) {
            Thread.sleep(100);
            said = onFx(() -> w.passProblem.getText());
        }
        assertTrue(said.contains("not right"), said);
        assertTrue(onFx(() -> texts(w.gate)).contains("Unlock cfucli"));
        assertFalse(trusted());
    }
}
