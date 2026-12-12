package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;
import leasegate.core.access.*;
import leasegate.core.access.Approval;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** D13, through the real knock door on a stand-in relay: a knock whose visitor stopped waiting is never shown and never
 *  answered, an answer that comes after the visitor stopped waiting starts nothing, and a fresh knock is answered, also
 *  when it comes while an older one of the same visitor is being asked about. */
class DoorFreshnessTest {

    static final String PASS = "throwaway-door-fresh-1";
    static String home;
    static NodeService service;
    static StandInRelay relay;
    static MachineKey visitor = MachineKey.of(VaultData.fresh());
    static volatile Function<String, Grant> window = d -> Grant.ONCE;
    static final List<String> asked = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("door-fresh-test").toString());
        ScratchHome.require();
        Vault.create(PASS.toCharArray());
        relay = new StandInRelay();
        service = new NodeService("df", new Settings().lanDirect(false).warren(false));
        service.vault.unlock(Wire.obj().put("passphrase", PASS));
        service.transport = new TransportChoice(relay, "relay stand-in", List.of());
        service.transportStamp = AccountStore.stamp();
        ContactPins.of(service.vault.require()).pin("visitor", visitor.publicKeyText(), "", true);
        service.gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Grant knock(String contact, String detail, boolean unverified) {
                asked.add(detail);
                return window.apply(detail);
            }
        });
    }

    @AfterAll
    static void stop() {
        service.gate.approver(null);
        try {
            service.close();
        } catch (RuntimeException ignored) {
        }
        RecordDb.shutdown();
        System.setProperty("user.home", home);
    }

    @BeforeEach
    void fresh() {
        asked.clear();
        window = d -> Grant.ONCE;
        if (service.host() != null) service.dispatch("end", Wire.obj());
    }

    static String me() {
        return service.vault.require().machineKey().publicKeyText();
    }

    /** A knock from the visitor, from node {@code node}, whose visitor waits until {@code until} (null: says nothing). */
    static Map.Entry<String, byte[]> knock(String node, Instant until, Instant at) {
        var p = Wire.obj().put("node", node).put("v", 2);
        if (until != null) p.put("until", until.toEpochMilli());
        if (at != null) p.put("at", at.toEpochMilli());
        return Knock.send(relay, visitor, me(), p);
    }

    static com.fasterxml.jackson.databind.JsonNode await(Map.Entry<String, byte[]> sent, Duration wait) {
        return Knock.awaitReply(relay, me(), sent, wait);
    }

    @Test
    void aKnockWhoseVisitorGaveUpIsNeverShownAndTheFreshOneIsAnswered() {
        var gone = knock("gave-up", Instant.now().minusSeconds(1), null);
        var fresh = knock("fresh", Instant.now().plusSeconds(60), null);
        service.knocks.open();
        var answer = await(fresh, Duration.ofSeconds(40));
        assertNotNull(answer, "the fresh knock is answered");
        assertTrue(answer.path("accepted").asBoolean(), answer.toString());
        assertEquals(1, asked.size(), "only the fresh knock is shown: " + asked);
        assertTrue(asked.getFirst().contains("fresh"), asked.getFirst());
        assertNull(await(gone, Duration.ofSeconds(2)), "the stale knock is not answered");
    }

    @Test
    void anOlderCfucliKnockIsDeadAfterTheTwoMinutesItWaits() {
        service.knocks.open();
        var old = knock("older", null, Instant.now().minus(Duration.ofMinutes(3)));
        assertNull(await(old, Duration.ofSeconds(5)));
        assertTrue(asked.isEmpty(), "a knock older than its visitor's wait is not shown: " + asked);
    }

    @Test
    void anAnswerAfterTheVisitorStoppedWaitingStartsNothing() {
        service.knocks.open();
        window = d -> {
            HostSession.sleep(Duration.ofSeconds(5));
            return Grant.ONCE;
        };
        var late = knock("late", Instant.now().plusSeconds(3), null);
        assertNull(await(late, Duration.ofSeconds(12)));
        HostSession.sleep(Duration.ofSeconds(1));
        assertEquals(1, asked.size());
        assertNull(service.host(), "no session for a visitor who had stopped waiting");
    }

    @Test
    void aSecondKnockWhileTheFirstIsAskedJoinsTheQuestionAndGetsTheAnswer() throws Exception {
        service.knocks.open();
        var release = new CountDownLatch(1);
        window = d -> {
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Grant.ONCE;
        };
        knock("first", Instant.now().plusSeconds(60), null);
        for (var i = 0; i < 100 && asked.isEmpty(); i++) HostSession.sleep(Duration.ofMillis(100));
        assertEquals(1, asked.size(), "the first knock is being asked about");
        var second = knock("second", Instant.now().plusSeconds(60), null);
        HostSession.sleep(Duration.ofSeconds(2));
        release.countDown();
        var answer = await(second, Duration.ofSeconds(30));
        assertNotNull(answer, "the knock the visitor waits on is answered");
        assertTrue(answer.path("accepted").asBoolean(), answer.toString());
        HostSession.sleep(Duration.ofSeconds(1));
        assertEquals(1, asked.size(), "one question for one visitor: " + asked);
    }
}
