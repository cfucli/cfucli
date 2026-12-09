package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Real nodes of one scratch home: "ha" holds the vault open; "hb" and "hc" start locked and ask ha
 *  for it instead of the passphrase. A process ha does not trust is asked about in ha's window (a
 *  stand-in here); with no window ha refuses at once; refused, the asker stays locked; approved, it
 *  also trusts the windows ha trusts. The window ha trusts gets it for a node in its own process
 *  without anyone being asked (Home's connect, 0.8.6). */
class DelegatedUnlockTest {

    static final String PASS = "correct horse";
    static String home;
    static NodeServer a, b, c;
    static final AtomicReference<Boolean> answer = new AtomicReference<>();
    static final AtomicInteger asked = new AtomicInteger();
    static final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    static final PeerIdentity other = PeerIdentity.resolve(ProcessHandle.current().parent().orElseThrow().pid());

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("delegated-test").toString());
        Vault.create(PASS.toCharArray());
        a = NodeServer.start("ha", new NodeService("ha", new Settings().lanDirect(false)));
        b = NodeServer.start("hb", new NodeService("hb", new Settings().lanDirect(false)));
        c = NodeServer.start("hc", new NodeService("hc", new Settings().lanDirect(false)));
        new NodeClient("ha").call("unlock", Map.of("passphrase", PASS), Duration.ofMinutes(1));
        a.service.gate.windows.add(other);
    }

    @AfterAll
    static void stop() {
        a.close();
        b.close();
        c.close();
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

    static boolean unlock(NodeServer s) {
        return s.service.dispatch("unlock", Wire.request("unlock", Map.of("delegate", true)).get("args")).path("unlocked").asBoolean();
    }

    @Test
    void anotherProcessIsHandedTheVaultOnlyWhenTheWindowApproves() {
        a.service.gate.windows.byPid.remove(me.pid());
        var before = asked.get();
        window(null);
        assertFalse(unlock(b), "no window on ha: nobody to approve, hb stays locked");
        window(false);
        assertFalse(unlock(b), "refused in the window");
        assertEquals(before + 1, asked.get());
        window(true);
        assertTrue(unlock(b), "approved: hb has the vault without the passphrase");
        assertEquals(before + 2, asked.get());
        assertTrue(b.service.gate.trustedWindow(other), "the window ha trusts is trusted by hb too");
        assertEquals(a.service.vault.status().path("fingerprint").asText(), b.service.vault.status().path("fingerprint").asText());
    }

    @Test
    void theTrustedWindowGetsItForANodeInItsOwnProcessUnasked() {
        a.service.gate.windows.add(me);
        window(false);
        var before = asked.get();
        assertTrue(unlock(c), "the window ha trusts asks for its own in-process node: handed over");
        assertEquals(before, asked.get(), "nobody was asked");
        a.service.gate.windows.byPid.remove(me.pid());
    }
}
