package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Two cfucli processes holding one vault (PRP 000W, item 43): neither writes back a stale copy over
 *  the other's change, and each sees the other's change on its next read. One holder runs in a
 *  second JVM, so the lock is proved across processes, not only threads. Runs in a scratch home. */
class VaultTwoHoldersTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("two-holders-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void staleHolderKeepsTheOthersChangeAndSeesIt() {
        var a = Vault.create("correct horse".toCharArray());
        var b = Vault.openWithKey(a.handoverKey());
        b.data();
        a.change(d -> Contacts.add(d, "asha", VaultData.fresh().publicKey(), ""));
        b.change(d -> Contacts.add(d, "ben", VaultData.fresh().publicKey(), ""));
        var names = Vault.open("correct horse".toCharArray()).data().contacts().stream().map(Contact::name).toList();
        assertEquals(List.of("asha", "ben"), names.stream().sorted().toList(), "both kept");
        assertEquals(2, a.data().contacts().size(), "the first holder sees the second's contact");
        assertEquals(2, b.data().contacts().size());
        Vault.reset();
    }

    @Test
    void twoProcessesWritingAtOnceLoseNothing() throws Exception {
        var near = Vault.create("correct horse".toCharArray());
        var java = ProcessHandle.current().info().command().orElse("java");
        var child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), VaultWriterProbe.class.getName(),
                System.getProperty("user.home"), "far", "40").redirectErrorStream(true).start();
        try (var in = child.getOutputStream()) {
            in.write((Base64.getEncoder().encodeToString(near.handoverKey()) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        for (var i = 0; i < 40; i++) {
            var name = "near-" + i;
            near.change(d -> d.withSecret(name, Map.of("by", "near")));
        }
        var out = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(child.waitFor(60, TimeUnit.SECONDS) && child.exitValue() == 0, out);
        var secrets = Vault.open("correct horse".toCharArray()).data().secrets();
        assertEquals(81, secrets.size(), "every write of both processes is in the vault, and the revision counter");
        assertEquals(81, Vault.revisionOf(Vault.open("correct horse".toCharArray()).data()), "one revision per write");
        assertEquals(81, near.data().secrets().size(), "and this holder sees the other's");
        Vault.reset();
    }
}
