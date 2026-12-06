package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The words of the relay's daily budget (prp 000Y): a day line, never a month, and the old month-shaped answer still reads. */
class RelayQuotaTest {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    static RelayUsage day(long used, long share, boolean over, String refused) {
        return RelayQuota.from(LocalWire.parse("""
                {"period":"day","month":"2026-12-07","usedBytes":%d,"quotaBytes":%d,"leftBytes":%d,"resetAt":"2026-12-07T00:00:00.000Z",
                 "poolBytes":7158278826,"poolUsedBytes":1000,"users":200,"over":%b,"busy":false,"refused":%s}
                """.formatted(used, share, Math.max(0, share - used), over, refused == null ? "null" : "\"" + refused + "\"")));
    }

    @Test
    void withinTheShareItIsADayLine() {
        var line = RelayQuota.statusLine(day(12L << 20, 34L << 20, false, null), IST);
        assertEquals("Relay today: 12 MiB of your 34 MiB share, resets 05:30 your time", line);
        assertFalse(line.contains("month"));
    }

    @Test
    void overTheShareButAllowed() {
        var line = RelayQuota.statusLine(day(80L << 20, 34L << 20, true, null), IST);
        assertEquals("Relay today: 80 MiB, over your 34 MiB share, allowed while the relay has room, resets 05:30 your time", line);
    }

    @Test
    void refusedSaysWhatStillWorks() {
        var u = day(80L << 20, 34L << 20, true, "you have used your share of today and the relay is busy; it frees at 00:00 UTC");
        var line = RelayQuota.statusLine(u, IST);
        assertTrue(line.startsWith("Relay today: not available to you now, resets 05:30 your time"), line);
        assertTrue(line.contains("hole-punched"));
        assertTrue(RelayQuota.refusedMessage(u).contains("00:00 UTC"));
    }

    @Test
    void anOldMonthShapedAnswerStillReads() {
        var u = RelayQuota.from(LocalWire.parse("""
                {"month":"2026-12","usedBytes":1288490188,"quotaBytes":42949672960,"leftBytes":41661182772,"resetAt":"2027-01-01T00:00:00.000Z","busy":false,"refused":null}
                """));
        assertFalse(RelayQuota.daily(u));
        assertEquals("Relay 1.2 GiB of 40.0 GiB used, 38.8 GiB left until 1 Jan 2027", RelayQuota.statusLine(u, IST));
    }

    @Test
    void theJsonCarriesTheDayFields() {
        var j = RelayQuota.json(day(1L << 20, 34L << 20, false, null));
        assertTrue(j.contains("\"period\":\"day\"") && j.contains("\"poolBytes\":7158278826") && j.contains("\"users\":200"), j);
    }
}
