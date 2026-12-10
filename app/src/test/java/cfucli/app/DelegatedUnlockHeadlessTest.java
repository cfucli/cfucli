package cfucli.app;

import module java.base;
import cfucli.node.*;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static cfucli.app.ApprovalWindowHeadlessTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** A new cfucli node asks the daemon, not the human, for the passphrase (user, 2026-12-06): node
 *  "da" holds the vault open and this test process is its trusted window with the approver link;
 *  node "db" starts locked and asks da, and db is unlocked without the passphrase being typed. */
class DelegatedUnlockHeadlessTest {

    static String home;
    static NodeServer da, db;
    static NodeService dbService;

    @BeforeAll
    static void begin() throws Exception {
        ApprovalWindowHeadlessTest.start();
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("delegated-e2e").toString());
        Vault.create(PASS.toCharArray());
        da = NodeServer.start("da", new NodeService("da", new Settings().lanDirect(false)));
        dbService = new NodeService("db", new Settings().lanDirect(false));
        db = NodeServer.start("db", dbService);
        new NodeClient("da").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
    }

    @AfterAll
    static void end() {
        da.close();
        db.close();
        System.setProperty("user.home", home);
    }

    /** This test process is da's trusted window and asks for db as Home's connect does for the node in its own process
     *  (0.8.6): handed over with no window at all. Since re-audit 1 (N1) a node asks only the node it was told to, as
     *  MainWindow.connectHere tells its own: the node this window is let in to. A window started as a process of its own
     *  (the named child) and anyone else asking are the node test's job (DelegatedUnlockTest). */
    @Test
    void theTrustedWindowsOwnNodeIsUnlockedWithoutAPopup() throws Exception {
        dbService.handoverFrom(NodeInfo.read("da").orElseThrow());
        var link = new ApproverLink(() -> "da");
        link.start();
        for (var i = 0; i < 50 && !link.connected(); i++) Thread.sleep(100);
        assertTrue(link.connected());
        var unlocked = CompletableFuture.supplyAsync(() -> new NodeClient("db").call("unlock", Map.of("delegate", true),
                NodeClient.APPROVAL_WAIT).path("unlocked").asBoolean(), r -> Thread.ofPlatform().daemon().start(r));
        assertTrue(unlocked.get(10, TimeUnit.SECONDS), "db unlocked without the passphrase");
        assertTrue(onFx(() -> javafx.stage.Window.getWindows().stream().noneMatch(javafx.stage.Window::isShowing)), "no popup");
        var me = new NodeClient("db").call("vault", Map.of(), Duration.ofSeconds(10));
        assertTrue(me.path("trusted").asBoolean(), "the window da trusts is trusted by db too");
    }
}
