package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Audit M4: a session started for a pinned machine's knock is opened by its sealed pairing, not by the 40-bit password,
 *  and the viewer refuses a host key on the relay other than the one the sealed answer named. */
class KeyedPairingTest {

    static Pairing sealed(HostIdentity id) {
        return new Pairing(id.pairingSecret(), id.publicKey());
    }

    @Test
    void theSealedPairingOpensAKeyedSessionAndBothEndsAgree() {
        var t = new LocalTransport(new LocalStore(), false, "test");
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        Handshake.announce(t, id, "host", "sh");
        var viewer = Handshake.join(t, id.sessionId(), sealed(id), false);
        var arrival = Handshake.pollViewer(t, id, null);
        assertNotNull(arrival, "the host accepts the viewer's tag");
        assertNotNull(viewer);
        assertEquals(Pairing.SECRET_BYTES, id.pairingSecret().length);
        assertTrue(id.keyed());
    }

    @Test
    void thePasswordDoesNotOpenAKeyedSession() {
        var t = new LocalTransport(new LocalStore(), false, "test");
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        Handshake.announce(t, id, "host", "sh");
        assertThrows(SecurityException.class, () -> Handshake.join(t, id.sessionId(), id.password(), false));
    }

    @Test
    void aHostKeySwappedOnTheRelayIsRefused() {
        var t = new LocalTransport(new LocalStore(), false, "test");
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        Handshake.announce(t, id, "host", "sh");
        // whoever runs the relay knows no pairing secret, so it can only put a key and a made-up tag of its own there
        var swapped = HostIdentity.keyed(id.sessionId(), id.password());
        Handshake.announce(t, swapped, "host", "sh");
        var e = assertThrows(SecurityException.class, () -> Handshake.join(t, id.sessionId(), sealed(id), false));
        assertTrue(e.getMessage().contains("in the middle"), e.getMessage());
    }

    @Test
    void aPasswordSessionStillOpensWithThePassword() {
        var t = new LocalTransport(new LocalStore(), false, "test");
        var id = HostIdentity.create(Ids.newSessionId(), Ids.newPassword());
        Handshake.announce(t, id, "host", "sh");
        assertNotNull(Handshake.join(t, id.sessionId(), id.password(), false));
        assertNotNull(Handshake.pollViewer(t, id, null));
        assertFalse(id.keyed());
    }

    @Test
    void aSealedPairingHasExactly256Bits() {
        var enc = Base64.getEncoder();
        var host = KeyExchange.encode(KeyExchange.newKeyPair().getPublic());
        assertThrows(IllegalArgumentException.class, () -> Pairing.keyed(enc.encodeToString(new byte[8]), enc.encodeToString(host)));
        assertTrue(Pairing.keyed(enc.encodeToString(new byte[32]), enc.encodeToString(host)).keyed());
    }
}
