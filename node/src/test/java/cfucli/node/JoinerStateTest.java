package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.record.RecordDb;
import cfucli.relay.Settings;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** D14 on the joiner's side (public CI run 48588525255): while the person at the host is still being asked, the joiner
 *  is waiting, not connected (status says WAITING_FOR_HOST, usable false); a no (or silence) makes it NOT_LET_IN; a yes
 *  makes it usable. Two nodes of one scratch home, a session on this machine only, as HostConsentTest. */
class JoinerStateTest {

    static String home;
    static NodeService host, joiner;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("joiner-state").toString());
        ScratchHome.require();
        Vault.create("throwaway joiner state 1".toCharArray());
        host = new NodeService("js-host", new Settings().lanDirect(false).warren(false));
        joiner = new NodeService("js-join", new Settings().lanDirect(false).warren(false));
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

    /** The window asking "someone is joining": answers when {@code answer} is completed. */
    static Approver window(CompletableFuture<Boolean> answer) {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public boolean allow(String sessionId, String detail) {
                try {
                    return answer.get(60, TimeUnit.SECONDS);
                } catch (Exception e) {
                    return false;
                }
            }
        };
    }

    static JsonNode viewer() {
        return joiner.dispatch("status", Wire.obj()).path("viewer");
    }

    static JsonNode until(String state) throws InterruptedException {
        var v = viewer();
        for (var i = 0; i < 100 && !state.equals(v.path("state").asText()); i++) {
            Thread.sleep(100);
            v = viewer();
        }
        return v;
    }

    /** "cfucli host --local", a join with its id and password, then what the joiner says while the host asks. */
    static void join() {
        var h = host.dispatch("host", Wire.obj().put("local", true));
        joiner.dispatch("join", Wire.obj().put("sessionId", h.path("sessionId").asText()).put("password", h.path("password").asText()));
    }

    @AfterEach
    void end() {
        host.gate.approver(null);
        for (var s : List.of(joiner, host)) {
            try {
                s.dispatch("end", Wire.obj());
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Test
    void whileTheHostAsksTheJoinerWaitsAndANoLeavesItNotLetIn() throws InterruptedException {
        var answer = new CompletableFuture<Boolean>();
        host.gate.approver(window(answer));
        join();
        Thread.sleep(1500);
        var waiting = viewer();
        assertEquals("WAITING_FOR_HOST", waiting.path("state").asText(), waiting.toString());
        assertFalse(waiting.path("usable").asBoolean(true), "not usable while the host's person is asked");
        assertTrue(waiting.path("detail").asText().contains("to let you in"), waiting.toString());
        answer.complete(false);
        var out = until("NOT_LET_IN");
        assertEquals("NOT_LET_IN", out.path("state").asText(), out.toString());
        assertFalse(out.path("usable").asBoolean(true));
        assertTrue(out.path("detail").asText().contains("did not let you in"), out.toString());
    }

    @Test
    void aYesMakesTheJoinerUsable() throws InterruptedException {
        var answer = new CompletableFuture<Boolean>();
        host.gate.approver(window(answer));
        join();
        Thread.sleep(1500);
        assertEquals("WAITING_FOR_HOST", viewer().path("state").asText());
        answer.complete(true);
        var in = until("HOST_RESPONDING");
        assertEquals("HOST_RESPONDING", in.path("state").asText(), in.toString());
        assertTrue(in.path("usable").asBoolean(false));
    }

    @Test
    void withNoWindowThePasswordIsTheConsentAndTheJoinerIsInAtOnce() throws InterruptedException {
        host.gate.approver(null);
        join();
        var in = until("HOST_RESPONDING");
        assertTrue(in.path("usable").asBoolean(false), in.toString());
    }
}
