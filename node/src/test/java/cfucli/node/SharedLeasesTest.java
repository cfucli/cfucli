package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.relay.Home;
import cfucli.relay.Vault;
import leasegate.core.access.*;
import leasegate.core.win.PeerIdentity;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Two nodes of one home: what the human approved in one is honoured by the other without asking again; withdrawn or
 *  cleared in one, it ends in both; an entry nobody sealed with the vault's key counts for nothing. */
class SharedLeasesTest {

    static final String PASS = "correct horse";
    static String home;
    static Vault vault;

    final PeerIdentity me = PeerIdentity.resolve(ProcessHandle.current().pid());
    final AtomicInteger asked = new AtomicInteger();
    NodeGate a, b;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("shared-leases-test").toString());
        Vault.create(PASS.toCharArray());
        vault = Vault.open(PASS.toCharArray());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @BeforeEach
    void fresh() {
        a = gate("na");
        b = gate("nb");
        a.revokeAll();
    }

    NodeGate gate(String name) {
        var g = new NodeGate(() -> VaultState.PRESENT, p -> Vault.open(p));
        g.share(name, () -> vault);
        return g;
    }

    Verdict call(NodeGate g) {
        return g.admit(me, () -> ProcessTree.rawChain(me.pid()), "exec", null, null, () -> {});
    }

    Approver approving() {
        return new Approver() {
            public Optional<Approval.Decision<CfuScope>> attest(Approval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return Optional.of(new Approval.Decision<>(r.chain().get(1), 10, 10, r.requested()));
            }

            public Optional<TrustApproval.Decision<CfuScope>> trust(TrustApproval.Request<CfuScope> r) {
                asked.incrementAndGet();
                return Optional.of(new TrustApproval.Decision<>(10, r.requested()));
            }
        };
    }

    static boolean allowed(Verdict v) {
        return !(v instanceof Verdict.Refuse);
    }

    @Test
    void approvedInOneNodeCountsInTheOther() {
        assertFalse(allowed(call(b)), "nothing approved yet, and nobody to ask in b");
        a.approver(approving());
        assertTrue(allowed(call(a)));
        assertEquals(1, asked.get());
        assertTrue(allowed(call(b)), "b honours what a's window approved");
        assertEquals(1, asked.get(), "nobody asked again");
        var listed = b.op(Wire.obj().put("do", "list")).path("leases");
        assertEquals("na", listed.get(0).path("node").asText(), "b lists the lease a gave");
    }

    @Test
    void withdrawnByItsShortIdItEndsEverywhere() {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        var id = a.op(Wire.obj().put("do", "list")).path("leases").get(0).path("id").asText();
        b.op(Wire.obj().put("do", "revoke").put("id", id.substring(0, 8)));
        a.approver(null);
        assertFalse(allowed(call(b)), "withdrawn in b: gone there");
        assertFalse(allowed(call(a)), "and in a, which gave it");
    }

    @Test
    void aClearInOneNodeEndsTheOthersOwnLeasesToo() {
        b.approver(approving());
        assertTrue(allowed(call(b)));
        b.approver(null);
        assertTrue(allowed(call(b)), "b's own lease");
        a.op(Wire.obj().put("do", "clear"));
        assertFalse(allowed(call(b)), "cleared in a: b's own lease ended as well");
    }

    @Test
    void anEntryNotSealedWithTheVaultsKeyIsIgnored() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        var text = Files.readString(SharedLeases.file("na"));
        var forged = text.replaceAll("\"mac\":\"[0-9a-f]+\"", "\"mac\":\"00\"");
        Files.writeString(Home.subdir("run").resolve("leases-evil.json"), forged);
        Files.delete(SharedLeases.file("na"));
        assertFalse(allowed(call(b)), "a forged copy of a's lease opens nothing");
        Files.delete(Home.subdir("run").resolve("leases-evil.json"));
    }

    @Test
    void deletingTheStateEndsEveryLeaseAndOldOnesNeverCountAgain() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        assertTrue(allowed(call(b)));
        Files.delete(SharedLeaseState.file());
        a.approver(null);
        assertFalse(allowed(call(b)), "no state: nothing shared counts");
        assertFalse(allowed(call(a)), "and the node that gave it ends its own too (fails closed)");
        a.approver(approving());
        assertTrue(allowed(call(a)), "asked again");
        a.approver(null);
        assertEquals(1, SharedLeases.live(vault).size(), "only the new lease, under a fresh epoch; the old sealed one never matches");
        assertTrue(allowed(call(b)));
    }

    @Test
    void aCorruptedStateCountsForNothing() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        a.approver(null);
        Files.writeString(SharedLeaseState.file(), "{\"epoch\":0,\"version\":999,\"revoked\":[],\"mac\":\"00\"}");
        assertFalse(allowed(call(b)), "a state that does not verify: nothing shared counts");
        assertTrue(SharedLeases.live(vault).isEmpty());
    }

    @Test
    void anOlderCopyPutBackDoesNotUndoAWithdrawal() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        a.approver(null);
        var before = Files.readAllBytes(SharedLeaseState.file());
        var id = a.op(Wire.obj().put("do", "list")).path("leases").get(0).path("id").asText();
        b.op(Wire.obj().put("do", "revoke").put("id", id));
        assertFalse(allowed(call(b)), "withdrawn");
        Files.write(SharedLeaseState.file(), before);
        assertFalse(allowed(call(b)), "the older sealed copy put back does not bring the lease back");
        assertFalse(allowed(call(a)));
    }

    /** Audit H1: whoever has the vault key can seal an entry; one that ends further out than any approval may last is
     *  ignored when it is checked (the audit sealed ten years of FULL for any program). */
    @Test
    void aSealedEntryLongerThanAnyApprovalCountsForNothing() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        a.approver(null);
        assertTrue(allowed(call(b)));
        var file = Wire.JSON.readTree(Files.readString(SharedLeases.file("na")));
        var g = (com.fasterxml.jackson.databind.node.ObjectNode) file.path("grants").get(0);
        g.put("expiresAt", Instant.now().plus(Duration.ofDays(3650)).toString());
        g.put("mac", SharedLeases.mac(SharedLeases.key(vault), SharedLeases.entryText("na", g)));
        Files.writeString(SharedLeases.file("na"), Wire.JSON.writeValueAsString(file));
        assertTrue(SharedLeases.sealed(SharedLeases.key(vault), "na", g), "properly sealed with the vault's key");
        assertFalse(allowed(call(b)), "ten years: no node honours it");
    }

    /** Audit I3: the text the leases list shows (detail, anchor) is under the seal, so editing it breaks the entry; an
     *  entry sealed the old way, before those fields were, is still honoured. */
    @Test
    void theDisplayFieldsAreSealedAndOldEntriesStillCount() throws IOException {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        var key = SharedLeases.key(vault);
        var file = Wire.JSON.readTree(Files.readString(SharedLeases.file("na")));
        var g = (com.fasterxml.jackson.databind.node.ObjectNode) file.path("grants").get(0);
        assertTrue(SharedLeases.sealed(key, "na", g));
        var shown = g.deepCopy();
        shown.put("detail", "only reads a list");
        assertFalse(SharedLeases.sealed(key, "na", shown), "an edited detail breaks the seal");
        shown = g.deepCopy();
        shown.put("anchor", "C:\\somewhere\\else.exe");
        assertFalse(SharedLeases.sealed(key, "na", shown), "so does an edited anchor");
        var old = g.deepCopy();
        old.put("mac", SharedLeases.mac(key, SharedLeases.legacyEntryText("na", old)));
        assertTrue(SharedLeases.sealed(key, "na", old), "sealed as before the update: still honoured");
    }

    /** Audit M8: Exit ends every approval in every node, the one that gave it too, with no key needed. */
    @Test
    void exitEndsEveryLeaseEverywhere() {
        a.approver(approving());
        assertTrue(allowed(call(a)));
        a.approver(null);
        assertTrue(allowed(call(b)));
        EndLeases.everywhere();
        assertFalse(allowed(call(b)), "shared: gone");
        assertFalse(allowed(call(a)), "and the node that gave it ends its own");
        assertTrue(SharedLeases.live(vault).isEmpty());
    }

    static JsonNode list(NodeGate g) {
        return g.op(Wire.obj().put("do", "list"));
    }
}
