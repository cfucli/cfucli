package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Nothing lasts for ever: a standing approval is a year at most, an old one without an end date is read
 *  as a year from when it was given, and the nudge starts at 90% of the time. */
class ApprovalsTest {

    static final String KEY = "a-key";
    static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");

    static VaultData with(Approval a) {
        return VaultData.fresh().withApprovals(List.of(a));
    }

    @Test
    void noTimeGivenIsFourHoursAndTooLongLeasesAreCappedAtAYear() {
        var d = Approvals.grant(VaultData.fresh(), KEY, null);
        var end = Approvals.ends(d.approvals().get(0));
        assertTrue(Duration.between(Instant.now(), end).toMinutes() >= 239);
        assertFalse(end.isAfter(Instant.now().plus(Duration.ofHours(4)).plusSeconds(5)));
        var year = Approvals.grant(VaultData.fresh(), KEY, Approvals.MAX);
        assertTrue(Duration.between(Instant.now(), Approvals.ends(year.approvals().get(0))).toDays() >= 364);
        var long5 = Approvals.grant(VaultData.fresh(), KEY, Duration.ofDays(2000));
        assertFalse(Approvals.ends(long5.approvals().get(0)).isAfter(Instant.now().plus(Approvals.MAX).plusSeconds(5)));
        var short8 = Approvals.grant(VaultData.fresh(), KEY, Duration.ofHours(8));
        assertTrue(Approvals.ends(short8.approvals().get(0)).isBefore(Instant.now().plus(Duration.ofHours(9))));
    }

    @Test
    void extendRenewsALeaseForItsOwnLength() {
        var start = Instant.now().minus(Duration.ofHours(7));
        var d = with(new Approval(KEY, start.plus(Duration.ofHours(8)).toString(), start.toString()));
        var e = Approvals.ends(Approvals.extend(d, KEY).approvals().get(0));
        assertTrue(Duration.between(Instant.now(), e).toMinutes() >= 479 && Duration.between(Instant.now(), e).toMinutes() <= 481, "8 hours again: " + e);
        var old = with(new Approval(KEY, null, Instant.now().minus(Duration.ofDays(350)).toString()));
        var r = Approvals.ends(Approvals.extend(old, KEY).approvals().get(0));
        assertTrue(Duration.between(Instant.now(), r).toDays() >= 364, "an old standing one is a year again");
        assertFalse(r.isAfter(Instant.now().plus(Approvals.MAX).plusSeconds(5)));
        assertThrows(IllegalArgumentException.class, () -> Approvals.extend(VaultData.fresh(), KEY));
    }

    @Test
    void anApprovalIsRefusedAfterItsEnd() {
        var a = new Approval(KEY, NOW.plus(Duration.ofDays(1)).toString(), NOW.minus(Duration.ofDays(10)).toString());
        assertTrue(Approvals.covering(with(a), KEY, NOW).isPresent());
        assertTrue(Approvals.covering(with(a), KEY, NOW.plus(Duration.ofDays(1)).plusSeconds(1)).isEmpty());
        assertTrue(Approvals.prune(with(a), NOW.plus(Duration.ofDays(2))).approvals().isEmpty());
    }

    @Test
    void anOldStandingApprovalWithoutAnEndIsAYearFromWhenItWasGiven() {
        var given = NOW.minus(Duration.ofDays(100));
        var old = new Approval(KEY, null, given.toString());
        assertEquals(given.plus(Approvals.MAX), Approvals.ends(old));
        assertTrue(Approvals.covering(with(old), KEY, NOW).isPresent());
        var ancient = new Approval(KEY, null, NOW.minus(Duration.ofDays(400)).toString());
        assertTrue(Approvals.covering(with(ancient), KEY, NOW).isEmpty(), "older than a year: over");
    }

    @Test
    void theNudgeStartsAtNinetyPercent() {
        var start = NOW.minus(Duration.ofDays(89));
        var a = new Approval(KEY, start.plus(Duration.ofDays(100)).toString(), start.toString());
        assertFalse(Approvals.nudge(a, NOW), "89 of 100 days");
        assertTrue(Approvals.nudge(a, NOW.plus(Duration.ofDays(1))), "90 of 100 days");
        assertFalse(Approvals.nudge(a, start.plus(Duration.ofDays(100)).plusSeconds(1)), "ended, not nudged");
    }
}
