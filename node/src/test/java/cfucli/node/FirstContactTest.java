package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Audit H5: connecting by email or by name. The rendezvous carries the approver's machine key and nothing that opens a
 *  session; the session comes from a sealed knock; each side pins the other on first use and refuses a different key
 *  for the same person afterwards. Both ends run here on one stand-in relay, with contact lists in memory. */
class FirstContactTest {

    static final Duration WAIT = Duration.ofSeconds(20);
    static final String REQUESTER = "r@example.org", APPROVER = "a@example.org";

    static MachineKey key() {
        return MachineKey.of(VaultData.fresh());
    }

    /** A contact list in memory, with the vault's own rules. */
    static ContactPins pins(AtomicReference<VaultData> d) {
        return new ContactPins() {
            public Optional<Contact> byKey(String k) {
                return Contacts.byKey(d.get(), k);
            }

            public Optional<Contact> byName(String n) {
                return Contacts.find(d.get(), n);
            }

            public void pin(String n, String k, String notes) {
                d.updateAndGet(x -> Contacts.add(x, n, k, notes));
            }
        };
    }

    /** What NodeService.startHost gives back for a keyed session. */
    static JsonNode started(HostIdentity id) {
        var enc = Base64.getEncoder();
        return Wire.obj().put("sessionId", id.sessionId()).put("pairing", enc.encodeToString(id.pairingSecret()))
                .put("hostKey", enc.encodeToString(id.publicKey())).put("shell", "sh");
    }

    record Run(JsonNode visited, JsonNode hosted, HostIdentity id) {}

    /** The approver answers with its card and waits; the requester reads the card from the answer and knocks. */
    static Run connect(RelayTransport t, MachineKey a, ContactPins pa, MachineKey r, ContactPins pr, String card) throws Exception {
        var requestId = "req-" + System.nanoTime();
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        var hosted = CompletableFuture.supplyAsync(() -> FirstContact.host(t, a, cursor, requestId, REQUESTER, pa, WAIT, () -> started(id)));
        var given = card != null ? card : FirstContact.card(FirstContact.cardReason(a)).orElseThrow();
        var visited = FirstContact.visit(t, r, "laptop", requestId, APPROVER, given, pr, WAIT);
        return new Run(visited, hosted.get(30, TimeUnit.SECONDS), id);
    }

    @Test
    void theCardIsTheKeyAndTheWordsFitTheDirectory() {
        var a = key();
        var reason = FirstContact.cardReason(a);
        assertTrue(reason.length() <= 200, reason.length() + " characters: the directory keeps 200 of a reason");
        assertTrue(reason.startsWith(FirstContact.UPDATE), "a cfucli 0.8.6 shows the words first");
        assertEquals(a.publicKeyText(), FirstContact.card(reason).orElseThrow());
        assertTrue(FirstContact.card("declined").isEmpty());
        assertTrue(FirstContact.card("busy [k2:not a key]").isEmpty());
        assertFalse(reason.toLowerCase().contains("password:"), "no password in the answer");
    }

    @Test
    void firstUsePinsBothSidesAndTheSecondTimeIsKnown() throws Exception {
        var t = new StandInRelay();
        var a = key();
        var r = key();
        var da = new AtomicReference<>(VaultData.fresh());
        var dr = new AtomicReference<>(VaultData.fresh());
        var first = connect(t, a, pins(da), r, pins(dr), null);

        var v = first.visited();
        assertEquals(first.id().sessionId(), v.path("sessionId").asText());
        assertEquals(Base64.getEncoder().encodeToString(first.id().pairingSecret()), v.path("pairing").asText());
        assertFalse(v.has("password"), "the requester joins with the sealed pairing");
        assertTrue(v.path("firstUse").asBoolean());
        assertEquals(a.fingerprint(), v.path("theirKey").asText());
        assertEquals(r.fingerprint(), v.path("yourKey").asText());
        assertTrue(first.hosted().path("firstUse").asBoolean());
        assertEquals(r.fingerprint(), first.hosted().path("theirKey").asText());
        assertFalse(first.hosted().has("pairing"), "the approver's cli never sees what opens the session");

        assertEquals(r.publicKeyText(), Contacts.get(da.get(), REQUESTER).publicKey());
        assertEquals(a.publicKeyText(), Contacts.get(dr.get(), APPROVER).publicKey());

        var second = connect(t, a, pins(da), r, pins(dr), null);
        assertFalse(second.visited().path("firstUse").asBoolean());
        assertFalse(second.hosted().path("firstUse").asBoolean());
        assertEquals(1, da.get().contacts().size());
    }

    @Test
    void aSwappedCardForSomeonePinnedIsRefused() {
        var t = new StandInRelay();
        var a = key();
        var r = key();
        var middle = key();
        var dr = new AtomicReference<>(Contacts.add(VaultData.fresh(), APPROVER, a.publicKeyText(), ""));
        var e = assertThrows(SecurityException.class, () -> FirstContact.visit(t, r, "laptop", "req-1", APPROVER,
                middle.publicKeyText(), pins(dr), Duration.ofSeconds(2)));
        assertTrue(e.getMessage().contains("in the middle"), e.getMessage());
        assertTrue(t.store.read(Knock.knocks(Knock.mailbox(middle.publicKeyText())), "0-0", 10, Duration.ZERO).isEmpty(), "nothing was sent to it");
    }

    @Test
    void theApproverRefusesAnotherKeyForSomeonePinnedAndStillWaitsForTheRightOne() throws Exception {
        var t = new StandInRelay();
        var a = key();
        var r = key();
        var middle = key();
        var da = new AtomicReference<>(Contacts.add(VaultData.fresh(), REQUESTER, r.publicKeyText(), ""));
        var requestId = "req-2";
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        var hosted = CompletableFuture.supplyAsync(() -> FirstContact.host(t, a, cursor, requestId, REQUESTER, pins(da), WAIT, () -> started(id)));

        var dm = new AtomicReference<>(VaultData.fresh());
        var e = assertThrows(IllegalStateException.class, () -> FirstContact.visit(t, middle, "x", requestId, APPROVER,
                a.publicKeyText(), pins(dm), WAIT));
        assertTrue(e.getMessage().contains("another key pinned"), e.getMessage());

        var dr = new AtomicReference<>(VaultData.fresh());
        var v = FirstContact.visit(t, r, "laptop", requestId, APPROVER, a.publicKeyText(), pins(dr), WAIT);
        assertEquals(id.sessionId(), v.path("sessionId").asText());
        assertFalse(hosted.get(30, TimeUnit.SECONDS).path("firstUse").asBoolean());
    }

    @Test
    void aKnockForAnotherRequestIsNotAnswered() {
        var t = new StandInRelay();
        var a = key();
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        Knock.send(t, key(), a.publicKeyText(), KnockAnswer.knock("x").put(FirstContact.REQUEST, "some-other-request"));
        var started = new AtomicBoolean();
        var e = assertThrows(IllegalStateException.class, () -> FirstContact.host(t, a, cursor, "req-3", REQUESTER,
                pins(new AtomicReference<>(VaultData.fresh())), Duration.ofSeconds(2), () -> {
                    started.set(true);
                    return Wire.obj();
                }));
        assertTrue(e.getMessage().contains("did not come"), e.getMessage());
        assertFalse(started.get(), "no session was started");
    }

    @Test
    void aKnockAnswerIsKeyedOnlyForAVisitorThatAsks() {
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        var keyed = KnockAnswer.accepted(started(id));
        assertFalse(keyed.has("password"));
        assertEquals(id.sessionId(), KnockAnswer.joinArgs(keyed).path("sessionId").asText());
        assertTrue(KnockAnswer.joinArgs(keyed).has("pairing"));
        var older = KnockAnswer.accepted(Wire.obj().put("sessionId", "123456789").put("password", "ABCDEFGH"));
        assertEquals("ABCDEFGH", KnockAnswer.joinArgs(older).path("password").asText());
        assertTrue(KnockAnswer.keyedVisitor(KnockAnswer.knock("n")));
        assertFalse(KnockAnswer.keyedVisitor(Wire.obj().put("node", "n")), "a cfucli 0.8.6 knock gets the password, sealed as before");
        assertFalse(KnockAnswer.shown(started(id)).has("pairing"));
    }

    @Test
    void anOlderApproverIsNamedAndNotJoined() {
        var said = FirstContact.olderPeer(APPROVER);
        assertTrue(said.contains("not joining") && said.contains("cfucli update"), said);
    }
}
