package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** D14 (runner matrix on 0.8.7): a session the cli started with "cfucli host", on the node an open cfucli window started
 *  in a process of its own, let a viewer with the id and password in without asking anybody; the README says the host
 *  asks before letting a viewer in and refuses on silence. The window linked to that node is asked now; with no window
 *  at all the password stays the consent. Two nodes of one scratch home, a session on this machine only. */
class HostConsentTest {

    static String home;
    static NodeService host, joiner;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("host-consent").toString());
        ScratchHome.require();
        Vault.create("throwaway host consent 1".toCharArray());
        host = new NodeService("hc-host", new Settings().lanDirect(false).warren(false));
        joiner = new NodeService("hc-join", new Settings().lanDirect(false).warren(false));
    }

    @AfterAll
    static void stop() {
        for (var s : List.of(joiner, host)) {
            try {
                s.close();
            } catch (RuntimeException ignored) {
            }
        }
        RecordDb.shutdown();
        System.setProperty("user.home", home);
    }

    /** A stand-in for the main window over its link: answers "someone is joining" with {@code yes}. */
    static Approver window(boolean yes, AtomicInteger asked) {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public boolean allow(String sessionId, String detail) {
                asked.incrementAndGet();
                return yes;
            }
        };
    }

    /** "cfucli host --local" on the host node, then a join with the id and password; whether the host let the viewer in
     *  within 10 seconds. */
    static boolean joins() throws InterruptedException {
        var h = host.dispatch("host", Wire.obj().put("local", true));
        try {
            try {
                joiner.dispatch("join", Wire.obj().put("sessionId", h.path("sessionId").asText()).put("password", h.path("password").asText()));
            } catch (RuntimeException e) {
                return false;
            }
            for (var i = 0; i < 100; i++) {
                if (host.host() != null && host.host().connected()) return true;
                Thread.sleep(100);
            }
            return false;
        } finally {
            try {
                joiner.dispatch("end", Wire.obj());
            } catch (RuntimeException ignored) {
            }
            host.dispatch("end", Wire.obj());
        }
    }

    @Test
    void theLinkedWindowIsAskedAndANoKeepsTheViewerOut() throws InterruptedException {
        var asked = new AtomicInteger();
        host.gate.approver(window(false, asked));
        try {
            assertFalse(joins(), "the window said no (or nobody answered): nobody joins");
            assertTrue(asked.get() >= 1, "the person in the window was asked");
            host.gate.approver(window(true, asked));
            var before = asked.get();
            assertTrue(joins(), "the window said yes");
            assertEquals(before + 1, asked.get());
        } finally {
            host.gate.approver(null);
        }
    }

    @Test
    void withNoWindowThePasswordIsTheConsent() throws InterruptedException {
        host.gate.approver(null);
        assertTrue(joins(), "a node nobody watches: holding the password is the consent, as before");
    }
}
