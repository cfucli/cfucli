package cfucli.node;

import module java.base;
import cfucli.relay.Settings;
import leasegate.core.access.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit M5 (user: "Ask there every time"): the far side's recording is asked of the person at the host, in the window
 *  the node runs in or the main window linked to it; with neither, nobody can be asked and it is refused. The far side
 *  sets only the words and the frame rate. */
class VideoFarConsentTest {

    static String home;
    static NodeService service;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("video-far-test").toString());
        service = new NodeService("vf", new Settings().lanDirect(false));
    }

    @AfterAll
    static void stop() {
        service.consent(null);
        service.gate.approver(null);
        System.setProperty("user.home", home);
    }

    static Approver window(RecordConsent says, List<String> asked) {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public RecordConsent record(String who, String detail) {
                asked.add(who + " " + detail);
                return says;
            }
        };
    }

    @Test
    void withNoWindowNobodyIsAskedAndNothingIsRecorded() {
        service.consent(null);
        service.gate.approver(null);
        assertEquals(RecordConsent.NOBODY, service.video.far.askHere("123456789"));
        assertTrue(RecordConsent.NOBODY.told.contains("no cfucli window"));
    }

    @Test
    void theLinkedWindowIsAskedEveryTimeAndItsAnswerCounts() {
        service.consent(null);
        var asked = new ArrayList<String>();
        service.gate.approver(window(RecordConsent.NO, asked));
        assertEquals(RecordConsent.NO, service.video.far.askHere("123456789"));
        assertEquals(RecordConsent.NO, service.video.far.askHere("123456789"));
        assertEquals(2, asked.size(), "asked every time");
        assertTrue(asked.getFirst().contains("whole screen"), asked.getFirst());
        service.gate.approver(null);
    }

    @Test
    void theWindowTheNodeRunsInAsksFirst() {
        var asked = new ArrayList<String>();
        service.gate.approver(window(RecordConsent.NO, new ArrayList<>()));
        service.consent(new ConsentGate() {
            public boolean allow(String sessionId, String detail) {
                return false;
            }

            public RecordConsent record(String who, String detail) {
                asked.add(detail);
                return RecordConsent.YES;
            }
        });
        assertEquals(RecordConsent.YES, service.video.far.askHere("123456789"));
        assertEquals(1, asked.size());
        service.consent(null);
        service.gate.approver(null);
    }

    @Test
    void theFarSideSetsOnlyTheWordsAndTheFrameRate() {
        var req = Wire.obj().put("video", "start").put("title", "t").put("caption", "c").put("fps", 60).put("titleSeconds", 999)
                .put("folder", "C:/elsewhere").put("encoder", "ffmpeg").put("maxMinutes", 100000);
        var ok = VideoFar.allowed(req);
        assertEquals("t", ok.path("title").asText());
        assertEquals("c", ok.path("caption").asText());
        assertEquals(15, ok.path("fps").asInt());
        assertEquals(30, ok.path("titleSeconds").asInt());
        for (var k : List.of("folder", "encoder", "maxMinutes", "video")) assertFalse(ok.has(k), k);
    }

    @Test
    void theAnswerTravelsOverTheWindowLink() {
        var a = ApprovalWire.recorded(7, RecordConsent.TIMEOUT);
        assertTrue(a.path("ok").asBoolean());
        assertEquals(RecordConsent.TIMEOUT, RecordConsent.of(a.path("said").asText()));
        assertEquals(RecordConsent.NOBODY, RecordConsent.of("something an older window says"));
        assertEquals("record", ApprovalWire.kind(ApprovalWire.record(7, "who", "detail")));
    }
}
