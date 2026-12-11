package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit L1 (PRP 0016): an older sealed copy of vault.cfv put back (a sync restore, a backup, a program) does not
 *  bring back removed contacts in a process that already saw the newer one. Scratch home. */
class VaultRollbackTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("vault-rollback-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void anOlderCopyOfTheFileIsNotTakenBack() throws IOException {
        var pass = "correct horse".toCharArray();
        var v = Vault.create(pass);
        var other = MachineKey.of(VaultData.fresh()).publicKeyText();
        v.change(d -> Contacts.add(d, "test-a", other, ""));
        var old = Files.readAllBytes(Vault.path());
        assertEquals(1, v.data().contacts().size());
        v.change(d -> Contacts.remove(d, "test-a"));
        assertEquals(0, v.data().contacts().size());
        var revision = Vault.revisionOf(v.data());
        assertEquals(3, revision, "create, add, remove");

        Files.write(Vault.path(), old);
        Files.setLastModifiedTime(Vault.path(), FileTime.from(Instant.now().plusSeconds(5)));
        assertEquals(0, v.data().contacts().size(), "the removed contact stays removed in a process that saw the newer file");
        assertThrows(IllegalStateException.class, () -> v.change(d -> d), "and it will not write over the old copy either");

        var restarted = Vault.open(pass);
        assertEquals(1, restarted.data().contacts().size(), "a restarted cfucli takes the file as it is: that is the user's own restore");
    }
}
