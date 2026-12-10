package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Audits H5 and N3: connecting by email or by name. The rendezvous carries the approver's machine key and nothing that
 *  opens a session; the session comes from a sealed knock; a key is checked against the pinned contacts (verified,
 *  not verified, first meeting, or a new key for someone pinned), and what the person decided is kept. Both ends run
 *  here on one stand-in relay, with contact lists in memory. */
class FirstContactTest {

    static final Duration WAIT = Duration.ofSeconds(20);
    static final String REQUESTER = "r@example.org", APPROVER = "a@example.org";

    static MachineKey key() {
        return MachineKey.of(VaultData.fresh());
    }

    /** A contact list in memory, with the vault's own rules. */
    static ContactPins pins(AtomicReference<VaultData> d) {
        return new ContactPins() {
            public VaultData data() {
                return d.get();
            }

            public void change(UnaryOperator<VaultData> f) {
                d.updateAndGet(f);
            }
        };
    }

    static AtomicReference<VaultData> empty() {
        return new AtomicReference<>(VaultData.fresh());
    }

    /** What NodeService.startHost gives back for a keyed session. */
    static JsonNode started(HostIdentity id) {
        var enc = Base64.getEncoder();
        return Wire.obj().put("sessionId", id.sessionId()).put("pairing", enc.encodeToString(id.pairingSecret()))
                .put("hostKey", enc.encodeToString(id.publicKey())).put("shell", "sh");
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
    }

    @Test
    void aKeyIsCheckedAgainstThePinnedContacts() {
        var known = key();
        var unchecked = key();
        var other = key();
        var d = empty();
        var p = pins(d);
        p.pin(APPROVER, known.publicKeyText(), "", true);
        p.pin("b@example.org", unchecked.publicKeyText(), "", false);
        assertEquals(PinState.VERIFIED, FirstContact.check(p, APPROVER, known.publicKeyText()).state());
        assertEquals(PinState.UNVERIFIED, FirstContact.check(p, "b@example.org", unchecked.publicKeyText()).state());
        assertEquals(PinState.FIRST, FirstContact.check(p, "c@example.org", other.publicKeyText()).state());
        var o = FirstContact.check(p, APPROVER, other.publicKeyText());
        assertEquals(PinState.OTHER, o.state());
        assertEquals(APPROVER, o.contact().name());
        assertThrows(SecurityException.class, () -> FirstContact.mayGoOnUnverified(o, APPROVER), "a new key for someone pinned needs a person");
        assertDoesNotThrow(() -> FirstContact.mayGoOnUnverified(FirstContact.check(p, "c@example.org", other.publicKeyText()), "c@example.org"));
    }

    @Test
    void theKnockCarriesTheRequestAndTheAnswerIsAKeyedSession() throws Exception {
        var t = new StandInRelay();
        var a = key();
        var r = key();
        var requestId = "req-1";
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        var card = FirstContact.card(FirstContact.cardReason(a)).orElseThrow();
        var visited = CompletableFuture.supplyAsync(() -> FirstContact.knock(t, r, "laptop", requestId, APPROVER, card, WAIT));
        var arrived = FirstContact.awaitKnock(t, a, cursor, requestId, REQUESTER, pins(empty()), WAIT);
        assertNotNull(arrived);
        assertEquals(r.publicKeyText(), arrived.from());
        assertEquals(PinState.FIRST, arrived.pinned().state(), "held for the person to compare");
        var shown = FirstContact.open(arrived, () -> started(id));
        assertFalse(shown.has("pairing"), "the approver's cli never sees what opens the session");
        var join = visited.get(30, TimeUnit.SECONDS);
        assertEquals(id.sessionId(), join.path("sessionId").asText());
        assertEquals(Base64.getEncoder().encodeToString(id.pairingSecret()), join.path("pairing").asText());
        assertFalse(join.has("password"));
    }

    @Test
    void aRefusedKnockStartsNothingAndTheRequesterHearsIt() throws Exception {
        var t = new StandInRelay();
        var a = key();
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        var visited = CompletableFuture.supplyAsync(() -> FirstContact.knock(t, key(), "x", "req-2", APPROVER, a.publicKeyText(), WAIT));
        var arrived = FirstContact.awaitKnock(t, a, cursor, "req-2", REQUESTER, pins(empty()), WAIT);
        FirstContact.refuse(arrived, "they did not confirm your machine's key");
        var e = assertThrows(ExecutionException.class, () -> visited.get(30, TimeUnit.SECONDS));
        assertTrue(e.getCause().getMessage().contains("did not confirm"), e.getCause().getMessage());
    }

    @Test
    void aKnockForAnotherRequestIsNotTaken() {
        var t = new StandInRelay();
        var a = key();
        var cursor = t.lastId(Knock.knocks(Knock.mailbox(a.publicKeyText())));
        Knock.send(t, key(), a.publicKeyText(), KnockAnswer.knock("x").put(FirstContact.REQUEST, "some-other-request"));
        assertNull(FirstContact.awaitKnock(t, a, cursor, "req-3", REQUESTER, pins(empty()), Duration.ofSeconds(2)));
    }

    @Test
    void whatThePersonDecidedIsKept() {
        var me = key();
        var them = key();
        var d = empty();
        var p = pins(d);

        var notCompared = FirstContact.settle(p, APPROVER, FirstContact.check(p, APPROVER, them.publicKeyText()), them.publicKeyText(), false, me, Wire.obj());
        assertTrue(notCompared.path("firstUse").asBoolean());
        assertFalse(notCompared.path("verified").asBoolean());
        assertFalse(ContactTrust.verified(d.get(), them.publicKeyText()), "pinned on a first meeting without comparing: not verified");
        assertEquals(them.fingerprint(), notCompared.path("theirKey").asText());

        var compared = FirstContact.settle(p, APPROVER, FirstContact.check(p, APPROVER, them.publicKeyText()), them.publicKeyText(), true, me, Wire.obj());
        assertTrue(compared.path("verified").asBoolean());
        assertTrue(ContactTrust.verified(d.get(), them.publicKeyText()), "compared the next time: verified");

        var second = key();
        var another = FirstContact.settle(p, APPROVER, FirstContact.check(p, APPROVER, second.publicKeyText()), second.publicKeyText(), true, me, Wire.obj());
        assertEquals(APPROVER + " (2)", another.path("contact").asText(), "their second machine, after a person compared it");
        assertEquals(2, d.get().contacts().size());
        assertEquals(PinState.VERIFIED, FirstContact.check(p, APPROVER, second.publicKeyText()).state());
    }

    @Test
    void theComparisonShowsBothKeysAndThePinnedOne() {
        var me = key();
        var them = key();
        var d = empty();
        var p = pins(d);
        p.pin(APPROVER, key().publicKeyText(), "", true);
        var c = FirstContact.compare(APPROVER, FirstContact.check(p, APPROVER, them.publicKeyText()), them.publicKeyText(), me);
        assertEquals("other", c.path("state").asText());
        assertEquals(them.fingerprint(), c.path("theirKey").asText());
        assertEquals(me.fingerprint(), c.path("yourKey").asText());
        assertEquals(Contacts.get(d.get(), APPROVER).fingerprint(), c.path("pinnedKey").asText());
    }

    @Test
    void aKnockAnswerIsKeyedOnlyForAVisitorThatAsks() {
        var id = HostIdentity.keyed(Ids.newSessionId(), Ids.newPassword());
        var keyed = KnockAnswer.accepted(started(id));
        assertFalse(keyed.has("password"));
        assertTrue(KnockAnswer.joinArgs(keyed).has("pairing"));
        var older = KnockAnswer.accepted(Wire.obj().put("sessionId", "123456789").put("password", "ABCDEFGH"));
        assertEquals("ABCDEFGH", KnockAnswer.joinArgs(older).path("password").asText());
        assertTrue(KnockAnswer.keyedVisitor(KnockAnswer.knock("n")));
        assertFalse(KnockAnswer.keyedVisitor(Wire.obj().put("node", "n")), "a cfucli 0.8.6 knock gets the password, sealed as before");
    }

    @Test
    void aNameTheOtherSideChoseBecomesAPlainContactName() {
        assertEquals("evil x yz", FirstContact.name("--evil \"x\" y\\z"));
        assertTrue(cfucli.relay.Contacts.plainName(FirstContact.name("--node \"evil\"")));
        assertEquals("contact", FirstContact.name("--\""));
    }

    @Test
    void anOlderApproverIsNamedAndNotJoined() {
        var said = FirstContact.olderPeer(APPROVER);
        assertTrue(said.contains("not joining") && said.contains("cfucli update"), said);
    }
}
