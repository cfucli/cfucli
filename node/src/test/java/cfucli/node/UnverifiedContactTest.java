package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;
import leasegate.core.access.*;
import leasegate.core.access.Approval;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit N3: a contact pinned on a first meeting by email or name is marked not verified in the vault; it gets no lease
 *  or standing approval, its knock is asked with both keys and the "not verified" mark, and whatever the window answers
 *  only this one visit is let in; once marked verified (with the passphrase) it is an ordinary contact. */
class UnverifiedContactTest {

    static final String PASS = "throwaway-unverified-1";
    static String home;
    static NodeService service;
    static StandInRelay relay;

    @BeforeAll
    static void start() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("unverified-test").toString());
        ScratchHome.require();
        Vault.create(PASS.toCharArray());
        relay = new StandInRelay();
        service = new NodeService("uv", new Settings().lanDirect(false).warren(false));
        service.vault.unlock(Wire.obj().put("passphrase", PASS));
        service.transport = new TransportChoice(relay, "relay stand-in", List.of());
        service.transportStamp = AccountStore.stamp();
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

    record Asked(String contact, String detail, boolean unverified) {}

    @Test
    void anUnverifiedContactGetsOneVisitAndNothingStandingUntilVerified() throws Exception {
        var visitor = MachineKey.of(VaultData.fresh());
        var name = "x@example.org";
        ContactPins.of(service.vault.require()).pin(name, visitor.publicKeyText(), "", false);
        assertFalse(listed(name).path("verified").asBoolean(true), "the list says not verified");

        var e = assertThrows(IllegalStateException.class, () -> service.dispatch("approvals",
                Wire.obj().put("do", "grant").put("name", name).put("lease", "4h").put("passphrase", PASS)));
        assertTrue(e.getMessage().contains("not verified"), e.getMessage());

        // the window would give 30 days with the passphrase; only this visit is let in, nothing is kept
        var asked = new ArrayList<Asked>();
        service.gate.approver(new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                return Optional.empty();
            }

            public Grant knock(String contact, String detail, boolean unverified) {
                asked.add(new Asked(contact, detail, unverified));
                return Grant.standing(Duration.ofDays(30), PASS.toCharArray());
            }
        });
        var v = service.vault.require();
        var me = v.machineKey();
        var box = Knock.mailbox(me.publicKeyText());
        var sent = Knock.send(relay, visitor, me.publicKeyText(), KnockAnswer.knock("laptop"));
        var k = Knock.open(me, relay.store.read(Knock.knocks(box), "0-0", 10, Duration.ZERO).getLast().payload());
        service.knocks.answer(relay, box, v, k);
        var answer = Knock.awaitReply(relay, me.publicKeyText(), sent, Duration.ofSeconds(20));
        assertTrue(answer.path("accepted").asBoolean(), "let in for this visit: " + answer);
        assertEquals(1, asked.size());
        assertTrue(asked.getFirst().unverified());
        assertTrue(asked.getFirst().detail().contains("NOT VERIFIED") && asked.getFirst().detail().contains(visitor.fingerprint())
                && asked.getFirst().detail().contains(me.fingerprint()), asked.getFirst().detail());
        assertTrue(v.data().approvals().isEmpty(), "no lease or standing approval was kept");
        service.dispatch("end", Wire.obj());

        service.dispatch("contact", Wire.obj().put("do", "verify").put("name", name).put("passphrase", PASS));
        assertTrue(listed(name).path("verified").asBoolean(false));
        service.dispatch("approvals", Wire.obj().put("do", "grant").put("name", name).put("lease", "4h").put("passphrase", PASS));
        assertEquals(1, service.vault.require().data().approvals().size(), "verified: it can be approved");
    }

    @Test
    void aKeyAddedByHandIsVerifiedEvenWhereAnOldMarkWasLeft() {
        var key = MachineKey.of(VaultData.fresh()).publicKeyText();
        service.vault.require().change(d -> ContactTrust.unverified(d, key));
        service.dispatch("contact", Wire.obj().put("do", "add").put("name", "by hand").put("key", key).put("passphrase", PASS));
        assertTrue(listed("by hand").path("verified").asBoolean(false));
        service.dispatch("contact", Wire.obj().put("do", "remove").put("name", "by hand").put("passphrase", PASS));
        assertTrue(ContactTrust.verified(service.vault.require().data(), key), "removing it leaves no mark behind");
    }

    @Test
    void markingVerifiedAsksThePassphrase() {
        var key = MachineKey.of(VaultData.fresh()).publicKeyText();
        ContactPins.of(service.vault.require()).pin("y@example.org", key, "", false);
        assertThrows(RuntimeException.class, () -> service.dispatch("contact", Wire.obj().put("do", "verify").put("name", "y@example.org")
                .put("passphrase", "wrong passphrase")));
        assertFalse(listed("y@example.org").path("verified").asBoolean(true));
    }

    static com.fasterxml.jackson.databind.JsonNode listed(String name) {
        for (var c : service.dispatch("contact", Wire.obj()).path("contacts")) if (c.path("name").asText().equals(name)) return c;
        throw new AssertionError("no contact " + name);
    }
}
