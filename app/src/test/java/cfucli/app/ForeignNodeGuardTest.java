package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import cfucli.node.NodeException;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review N3: a node of this home that is not the app's own and does not run from this install gets no passphrase from the
 *  window (an attacker that holds home.lock and plants a node file); status and other calls still go through. */
class ForeignNodeGuardTest {

    static String home;
    static Process stranger;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("foreign-guard-test").toString());
        var win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        stranger = new ProcessBuilder(win ? List.of("ping", "-n", "60", "127.0.0.1") : List.of("sleep", "60"))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
    }

    @AfterAll
    static void restore() {
        stranger.destroyForcibly();
        System.setProperty("user.home", home);
    }

    final List<String> sent = new ArrayList<>();
    final cfucli.node.NodeLink recorder = (verb, args, timeout) -> {
        sent.add(verb);
        return JsonNodeFactory.instance.objectNode();
    };

    void plant(String node, long pid) {
        var start = ProcessHandle.of(pid).orElseThrow().info().startInstant().orElseThrow().toEpochMilli();
        new NodeInfo(node, 1, pid, 5, "cfucli-x", start, NodeInfo.HEADLESS).write();
    }

    @Test
    void aPassphraseIsNotSentToAProgramFromElsewhere() {
        plant("planted-x", stranger.pid());
        var link = new ForeignNodeGuard("planted-x", recorder);
        var e = assertThrows(NodeException.class, () -> link.call("unlock", Map.of("passphrase", "pw", "create", false), Duration.ofSeconds(1)));
        assertTrue(e.getMessage().contains("not sent"), e.getMessage());
        assertEquals(List.of(), sent, "nothing reached the node");
        link.call("status", Map.of(), Duration.ofSeconds(1));
        assertEquals(List.of("status"), sent, "a call with no passphrase still goes");
    }

    @Test
    void aNodeOfThisInstallIsRecognisedAndOneTheHandAcceptedToo() {
        plant("same-x", ProcessHandle.current().pid());
        new ForeignNodeGuard("same-x", recorder).call("unlock", Map.of("passphrase", "pw"), Duration.ofSeconds(1));
        assertEquals(List.of("unlock"), sent);
        sent.clear();
        plant("accepted-x", stranger.pid());
        ForeignNodeGuard.ACCEPTED.add(stranger.pid());
        try {
            new ForeignNodeGuard("accepted-x", recorder).call("unlock", Map.of("passphrase", "pw"), Duration.ofSeconds(1));
            assertEquals(List.of("unlock"), sent);
        } finally {
            ForeignNodeGuard.ACCEPTED.remove(stranger.pid());
        }
    }
}
