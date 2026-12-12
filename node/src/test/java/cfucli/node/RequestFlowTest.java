package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit H5, through the node's own verbs on the Upstash path: two nodes on one stand-in relay, "bob" asks "alice",
 *  alice approves, and bob joins a real shell session alice hosts, keyed by the sealed knock answer; nothing on the
 *  relay could open it. And with an older cfucli on either side nothing is joined and nothing is sealed to a key the
 *  relay could have swapped. Both nodes share one scratch home (one vault, so pinning fails as "own key"; pinning
 *  itself is FirstContactTest's). */
class RequestFlowTest {

    static final String PASS = "throwaway-request-flow-1";
    static String home;
    static StandInRelay relay;
    static NodeService alice, bob;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("request-flow").toString());
        ScratchHome.require();
        Vault.create(PASS.toCharArray());
        relay = new StandInRelay();
        alice = node("rf-alice", "alice");
        bob = node("rf-bob", "bob");
        // the stamp moves whenever a vault opens in this process, and a moved stamp makes a node choose its relay again
        for (var s : List.of(alice, bob)) s.transportStamp = AccountStore.stamp();
    }

    static NodeService node(String name, String identity) {
        var s = new NodeService(name, new Settings().lanDirect(false).warren(false).identityName(identity));
        s.vault.unlock(Wire.obj().put("passphrase", PASS));
        s.transport = new TransportChoice(relay, "Upstash stand-in", List.of());
        return s;
    }

    @AfterAll
    static void stop() {
        for (var s : new NodeService[] {bob, alice}) {
            try {
                s.close();
            } catch (RuntimeException ignored) {
            }
        }
        RecordDb.shutdown();
        System.setProperty("user.home", home);
    }

    @Test
    void bobAsksAliceApprovesAndBobJoinsAKeyedSession() throws Exception {
        var asked = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("identity", "alice").put("waitMs", 20_000)));
        String requestId = null;
        for (var i = 0; i < 100 && requestId == null; i++) {
            for (var r : alice.dispatch("requests", Wire.obj())) if (r.path("requesterIdentity").asText().equals("bob")) requestId = r.path("requestId").asText();
            if (requestId == null) Thread.sleep(100);
        }
        assertNotNull(requestId, "alice sees bob's request");
        var id = requestId;
        var approved = CompletableFuture.supplyAsync(() -> alice.dispatch("approve", Wire.obj().put("requestId", id)));

        // a first meeting stops on both sides before any session, with both keys to compare (audit N3)
        var bobCompares = asked.get(60, TimeUnit.SECONDS);
        assertTrue(bobCompares.path("compare").asBoolean(), bobCompares.toString());
        assertEquals("first", bobCompares.path("state").asText());
        assertNull(alice.host(), "nothing is started before the keys are compared");
        var bobGoesOn = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("ticket", bobCompares.path("ticket").asText()).put("confirmed", true).put("passphrase", PASS)));
        var aliceCompares = approved.get(60, TimeUnit.SECONDS);
        assertTrue(aliceCompares.path("compare").asBoolean(), aliceCompares.toString());
        assertEquals(bobCompares.path("yourKey").asText(), aliceCompares.path("theirKey").asText(), "each sees the key the other has");
        assertNull(alice.host(), "still nothing started: alice has not answered yet");
        var shown = alice.dispatch("approve", Wire.obj().put("ticket", aliceCompares.path("ticket").asText()).put("confirmed", true).put("passphrase", PASS));
        var joined = bobGoesOn.get(60, TimeUnit.SECONDS);
        assertTrue(alice.host().keyed(), "the session is keyed: its password opens nothing");
        assertEquals(alice.host().sessionId(), joined.path("sessionId").asText());
        assertNotNull(bob.viewer(), "bob is joined");
        assertTrue(joined.path("firstUse").asBoolean());
        assertTrue(shown.path("firstUse").asBoolean());
        assertFalse(shown.path("session").has("pairing"), "alice's cli never sees what opens the session");
        assertFalse(shown.path("session").has("password"));
        assertTrue(shown.has("pinError"), "one vault on both sides here: its own key is not pinned");
        bob.dispatch("end", Wire.obj());
        alice.dispatch("end", Wire.obj());
    }

    @Test
    void stoppingAtTheComparisonStartsNothing() throws Exception {
        var asked = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("identity", "erin").put("waitMs", 20_000)));
        var id = pending("erin", "bob", null);
        Presence.replyCard(relay, "bob", id, FirstContact.UPDATE, MachineKey.of(VaultData.fresh()).publicKeyText());
        var compares = asked.get(30, TimeUnit.SECONDS);
        assertTrue(compares.path("compare").asBoolean());
        var stopped = bob.dispatch("request", Wire.obj().put("ticket", compares.path("ticket").asText()));
        assertTrue(stopped.path("stopped").asBoolean());
        assertNull(bob.viewer());
        assertThrows(NoSuchElementException.class, () -> bob.dispatch("request", Wire.obj().put("ticket", compares.path("ticket").asText()).put("confirmed", true)),
                "a ticket is answered once");
    }

    /** Re-audit 2, R2-3: confirming a comparison makes a verified contact, so it needs the passphrase, as contact verify
     *  does; without it nothing is started and the ticket is over. */
    @Test
    void confirmingWithoutThePassphraseStartsNothing() throws Exception {
        var asked = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("identity", "frank").put("waitMs", 20_000)));
        var id = pending("frank", "bob", null);
        Presence.replyCard(relay, "bob", id, FirstContact.UPDATE, MachineKey.of(VaultData.fresh()).publicKeyText());
        var compares = asked.get(30, TimeUnit.SECONDS);
        assertTrue(compares.path("compare").asBoolean());
        var e = assertThrows(SecurityException.class, () -> bob.dispatch("request", Wire.obj().put("ticket", compares.path("ticket").asText())
                .put("confirmed", true)));
        assertTrue(e.getMessage().contains("passphrase"), e.getMessage());
        assertNull(bob.viewer(), "nothing joined");
        assertThrows(NoSuchElementException.class, () -> bob.dispatch("request", Wire.obj().put("ticket", compares.path("ticket").asText())
                .put("confirmed", true).put("passphrase", PASS)), "the ticket is over");
    }

    @Test
    void anOlderApproverIsNotJoined() throws Exception {
        // a 0.8.6 approver finds no reply key from a 0.8.7 requester and declines with its own words
        var asked = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("identity", "carol").put("waitMs", 20_000)));
        var id = pending("carol", "bob", null);
        Presence.reply(relay, "bob", id, new Presence.Reply(false, Presence.OLDER, null, null));
        var e = assertThrows(ExecutionException.class, () -> asked.get(30, TimeUnit.SECONDS));
        assertTrue(e.getCause().getMessage().contains("older cfucli") && e.getCause().getMessage().contains("not joining"), e.getCause().getMessage());

        // and a password in the clear, which only someone on the relay would write now, is never used
        var again = CompletableFuture.supplyAsync(() -> bob.dispatch("request", Wire.obj().put("identity", "carol").put("waitMs", 20_000)));
        var id2 = pending("carol", "bob", id);
        relay.putMeta(Channels.reply("bob", id2), Map.of("accepted", "1", "sessionId", "123456789", "password", "ABCDEFGH"), Presence.REPLY_TTL);
        var e2 = assertThrows(ExecutionException.class, () -> again.get(30, TimeUnit.SECONDS));
        assertTrue(e2.getCause().getMessage().contains("not joining"), e2.getCause().getMessage());
        assertNull(bob.viewer());
    }

    @Test
    void anOlderRequesterIsToldToUpdateAndNothingIsSealedToItsKey() throws Exception {
        // a 0.8.6 requester puts a one-time reply key in the reply hash, which the relay could have swapped
        var once = KeyExchange.newKeyPair();
        var id = Presence.sendRequest(relay, "alice", "dave", "old-laptop", once.getPublic());
        Thread.ofVirtual().start(() -> {
            try {
                alice.dispatch("approve", Wire.obj().put("requestId", id));
            } catch (RuntimeException expected) {
                // nobody knocks: the approve call gives up after its wait
            }
        });
        Map<String, String> reply = Map.of();
        for (var i = 0; i < 100 && !reply.containsKey("accepted"); i++) {
            reply = relay.getMeta(Channels.reply("dave", id));
            if (!reply.containsKey("accepted")) Thread.sleep(100);
        }
        assertEquals("0", reply.get("accepted"), "it reads as a refusal to a 0.8.6 requester");
        assertTrue(reply.get("reason").contains("cfucli update"), reply.get("reason"));
        for (var k : List.of("box", "epk", "sessionId", "password")) assertFalse(reply.containsKey(k), k);
        assertNull(alice.host(), "nothing was started for it");
    }

    static String pending(String to, String from, String not) throws InterruptedException {
        for (var i = 0; i < 100; i++) {
            for (var r : Presence.pollRequests(relay, to)) if (r.requesterIdentity().equals(from) && !r.requestId().equals(not)) return r.requestId();
            Thread.sleep(100);
        }
        throw new AssertionError("no request from " + from + " to " + to);
    }
}
