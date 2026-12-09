package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Audit M9: a contact let in without the passphrase (F3) is let in for at most 8 hours, whatever the window answered;
 *  longer is a lease kept with the passphrase (F4), which the node checks. */
class ContactLeaseCapTest {

    @Test
    void withoutThePassphraseAtMostEightHours() {
        assertEquals(Duration.ofHours(8), Grant.lease(Duration.ofDays(30)).lease());
        assertEquals(Duration.ofHours(4), Grant.lease(Duration.ofHours(4)).lease());
        assertEquals(Duration.ofDays(30), Grant.standing(Duration.ofDays(30), "p".toCharArray()).lease(), "with the passphrase");
        var fromAWindow = Wire.obj().put("ok", true).put("standing", false).put("leaseSeconds", Duration.ofDays(30).toSeconds());
        assertEquals(Duration.ofHours(8), ApprovalWire.grant(fromAWindow).lease(), "a window's answer over the wire too");
        assertNull(Grant.ONCE.lease());
    }
}
