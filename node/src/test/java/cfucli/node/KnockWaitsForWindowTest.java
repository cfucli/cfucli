package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** A knock read while the window is let in but not yet linked waits for the link instead of being refused (the
 *  approval-popup flake); with no window at all, it is answered at once as before. */
class KnockWaitsForWindowTest {

    static String home;
    static NodeService service;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("knock-wait-test").toString());
        service = new NodeService("kw", new Settings().lanDirect(false));
    }

    @AfterAll
    static void stop() {
        System.setProperty("user.home", home);
    }

    static final Approver WINDOW = new Approver() {
        public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
            return Optional.empty();
        }

        public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
            return Optional.empty();
        }
    };

    @Test
    void aTrustedWindowThatLinksALittleLaterIsAsked() throws Exception {
        var knocks = new NodeKnocks(service);
        knocks.openedAt = System.nanoTime() - Duration.ofMinutes(5).toNanos();
        service.gate.windows.add(PeerIdentity.resolve(ProcessHandle.current().pid()));
        service.gate.approver(null);
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
            }
            service.gate.approver(WINDOW);
        });
        var t0 = System.nanoTime();
        assertSame(WINDOW, knocks.linkedSoon());
        assertTrue(Duration.ofNanos(System.nanoTime() - t0).toMillis() >= 1000);
        service.gate.approver(null);
        service.gate.windows.clear();
    }

    @Test
    void withNoWindowAtAllTheAnswerIsAtOnce() {
        var knocks = new NodeKnocks(service);
        knocks.openedAt = System.nanoTime() - Duration.ofMinutes(5).toNanos();
        service.gate.windows.clear();
        service.gate.approver(null);
        var t0 = System.nanoTime();
        assertNull(knocks.linkedSoon());
        assertTrue(Duration.ofNanos(System.nanoTime() - t0).toMillis() < 500);
    }
}
