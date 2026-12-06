package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** An anonymous request's answer on the relay (PRP 000W, item 36): sealed to the requester's
 *  one-time key, so the relay holds neither the session id nor the password in the clear; another
 *  key does not open it; an older requester, with no key, is not answered in the clear; an older
 *  approver's clear answer is still read. */
class PresenceSealTest {

    static final String ID = "123456789", PASS = "s3cr3t-pw";

    final RelayTransport relay = new LocalTransport(new LocalStore());

    @Test
    void theAnswerIsSealedAndOnlyTheRequesterOpensIt() {
        var once = KeyExchange.newKeyPair();
        var requestId = Presence.sendRequest(relay, "asha", "ben", "far-box", once.getPublic());
        assertEquals(1, Presence.pollRequests(relay, "asha").size());
        Presence.reply(relay, "ben", requestId, new Presence.Reply(true, null, ID, PASS));
        var onRelay = relay.getMeta(Channels.reply("ben", requestId));
        assertTrue(onRelay.values().stream().noneMatch(v -> v.contains(ID) || v.contains(PASS)), "nothing readable on the relay: " + onRelay);
        assertThrows(SecurityException.class, () -> PresenceSeal.open(KeyExchange.newKeyPair().getPrivate(), requestId, onRelay));
        var got = Presence.awaitReply(relay, "ben", requestId, once.getPrivate(), Duration.ofSeconds(5));
        assertEquals(ID, got.sessionId());
        assertEquals(PASS, got.password());
    }

    @Test
    void anOlderRequesterIsNotAnsweredInTheClear() {
        relay.putMeta(Channels.request("asha"), Map.of("ben", "oldreq|far-box|" + Instant.now().toEpochMilli()), Presence.REQUEST_TTL);
        assertTrue(Presence.replyKey(relay, "ben", "oldreq").isEmpty());
        var e = assertThrows(IllegalStateException.class, () -> Presence.reply(relay, "ben", "oldreq", new Presence.Reply(true, null, ID, PASS)));
        assertTrue(e.getMessage().contains("older cfucli"), e.getMessage());
        assertTrue(relay.getMeta(Channels.reply("ben", "oldreq")).isEmpty(), "nothing written");
    }

    @Test
    void anOlderApproversClearAnswerIsStillRead() {
        var once = KeyExchange.newKeyPair();
        var requestId = Presence.sendRequest(relay, "asha", "ben", "far-box", once.getPublic());
        relay.putMeta(Channels.reply("ben", requestId), Map.of("accepted", "1", "sessionId", ID, "password", PASS), Presence.REPLY_TTL);
        var got = Presence.awaitReply(relay, "ben", requestId, once.getPrivate(), Duration.ofSeconds(5));
        assertEquals(PASS, got.password());
    }
}
