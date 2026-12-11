package cfucli.app;

import module java.base;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Review L2: take-over ends the node named in a plain file only when that is verifiably the node. A file that names
 *  some other program (a planted file, a reused pid) must leave that program running. */
class EvictKeepsForeignProcessTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("evict-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    static Process sleeper() throws IOException {
        var win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return new ProcessBuilder(win ? List.of("ping", "-n", "60", "127.0.0.1") : List.of("sleep", "60")).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    @Test
    void aForeignProgramNamedInTheFileIsNotEnded() throws Exception {
        var p = sleeper();
        try {
            var start = p.info().startInstant().orElseThrow().toEpochMilli();
            var held = new NodeInfo("foreign", 1, p.pid(), 5, "cfucli-foreign-x", start);
            assertFalse(held.endable(), "not a cfucli program");
            NodeHost.evict(held, Duration.ofSeconds(2));
            assertTrue(p.isAlive(), "the unrelated program still runs");
        } finally {
            p.destroyForcibly();
        }
    }

    @Test
    void aReusedPidIsNotEndable() {
        var me = ProcessHandle.current();
        assertFalse(NodeInfo.endable(me.info(), me.info().startInstant().orElseThrow().toEpochMilli() - 5000), "another start time");
        assertFalse(NodeInfo.endable(me.info(), 0), "no start time recorded");
    }

    @Test
    void aCfucliProgramWithTheRecordedStartIsEndable() {
        var info = new ProcessHandle.Info() {
            public Optional<String> command() { return Optional.of("C:\\apps\\cfucli\\cfucli.exe"); }
            public Optional<String> commandLine() { return Optional.empty(); }
            public Optional<String[]> arguments() { return Optional.empty(); }
            public Optional<Instant> startInstant() { return Optional.of(Instant.ofEpochMilli(1234)); }
            public Optional<Duration> totalCpuDuration() { return Optional.empty(); }
            public Optional<String> user() { return Optional.empty(); }
        };
        assertTrue(NodeInfo.endable(info, 1234));
        assertFalse(NodeInfo.endable(info, 1235));
    }
}
