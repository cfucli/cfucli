package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Two real nodes of one scratch home: "ha" holds the vault open, "hb" starts locked and asks ha
 *  for it instead of the passphrase. ha's window (a stand-in here) decides; with no window ha
 *  refuses at once; refused, hb stays locked. Approved, hb also trusts the windows ha trusts. */
class DelegatedUnlockTest {

    static final String PASS = "correct horse";
    static String home;
    static NodeServer a, b;
    static final AtomicReference<Boolean> answer = new AtomicReference<>();
    static final AtomicInteger asked = new AtomicInteger();

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("delegated-test").toString());
        Vault.create(PASS.toCharArray());
        a = NodeServer.start("ha", new NodeService("ha", new Settings().lanDirect(false)));
        b = NodeServer.start("hb", new NodeService("hb", new Settings().lanDirect(false)));
        new NodeClient("ha").asWindow().call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
    }

    @AfterAll
    static void stop() {
        a.close();
        b.close();
        System.setProperty("user.home", home);
    }

    static void window(Boolean approves) {
        answer.set(approves);
        a.service.gate.approver(approves == null ? null : new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return answer.get() ? Optional.of(new Approval.Decision<>(r.chain().get(0), 1, 1, r.requested())) : Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }
        });
    }

    static boolean unlockB() {
        return b.service.dispatch("unlock", Wire.request("unlock", Map.of("delegate", true)).get("args")).path("unlocked").asBoolean();
    }

    @Test
    void handedOverOnlyWhenTheWindowApproves() {
        window(null);
        assertFalse(unlockB(), "no window on ha: nobody to approve, hb stays locked");
        window(false);
        assertFalse(unlockB(), "refused in the window");
        assertEquals(1, asked.get());
        window(true);
        assertTrue(unlockB(), "approved: hb has the vault without the passphrase");
        assertEquals(2, asked.get());
        var me = PeerIdentity.resolve(ProcessHandle.current().pid());
        assertTrue(b.service.gate.trustedWindow(me), "the window ha trusts is trusted by hb too");
        assertEquals(a.service.vault.status().path("fingerprint").asText(), b.service.vault.status().path("fingerprint").asText());
    }
}
