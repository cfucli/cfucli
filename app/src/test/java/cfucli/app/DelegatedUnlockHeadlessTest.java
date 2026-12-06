package cfucli.app;

import module java.base;
import javafx.scene.input.KeyCode;
import cfucli.node.*;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import org.junit.jupiter.api.*;

import static cfucli.app.ApprovalWindowHeadlessTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** A new cfucli process asks the daemon, not the human, for the passphrase (user, 2026-12-06): node
 *  "da" holds the vault open and this test process is its trusted window with the approver link;
 *  node "db" starts locked, asks da, leasegate's window opens here naming db, F2 answers, and db is
 *  unlocked without the passphrase being typed. */
class DelegatedUnlockHeadlessTest {

    static String home;
    static NodeServer da, db;

    @BeforeAll
    static void begin() throws Exception {
        ApprovalWindowHeadlessTest.start();
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("delegated-e2e").toString());
        Vault.create(PASS.toCharArray());
        da = NodeServer.start("da", new NodeService("da", new Settings().lanDirect(false)));
        db = NodeServer.start("db", new NodeService("db", new Settings().lanDirect(false)));
        new NodeClient("da").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
    }

    @AfterAll
    static void end() {
        da.close();
        db.close();
        System.setProperty("user.home", home);
    }

    @Test
    void theSecondNodeIsUnlockedByF2InTheWindow() throws Exception {
        var link = new ApproverLink(() -> "da");
        link.start();
        for (var i = 0; i < 50 && !link.connected(); i++) Thread.sleep(100);
        assertTrue(link.connected());
        var unlocked = CompletableFuture.supplyAsync(() -> new NodeClient("db").call("unlock", Map.of("delegate", true),
                NodeClient.APPROVAL_WAIT).path("unlocked").asBoolean(), r -> Thread.ofPlatform().daemon().start(r));
        var w = window("asks to open the vault");
        Thread.sleep(2600);
        press(w, KeyCode.F2);
        assertTrue(unlocked.get(30, TimeUnit.SECONDS), "db unlocked without the passphrase");
        var me = new NodeClient("db").call("vault", Map.of(), Duration.ofSeconds(10));
        assertTrue(me.path("trusted").asBoolean(), "the window da trusts is trusted by db too");
    }
}
