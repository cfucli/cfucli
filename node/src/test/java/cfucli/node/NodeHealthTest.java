package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The node's own report reads its handle count, and paging the working set out costs nothing but RAM. */
class NodeHealthTest {

    @Test
    void readsItsOwnHandleCount() {
        var n = NodeHealth.handles();
        if (cfucli.relay.Platform.isWindows()) assertTrue(n > 10, "handles: " + n);
        else assertEquals(-1, n);
    }

    @Test
    void namesTheThreadsWhenAsked() {
        var threads = Thread.getAllStackTraces().keySet();
        var plain = NodeHealth.line(1234, threads, false);
        assertTrue(plain.contains("threads " + threads.size()) && plain.contains("handles 1234"), plain);
        assertFalse(plain.contains("most threads"), plain);
        assertTrue(NodeHealth.line(1234, threads, true).contains("most threads: "), "grouped by name");
    }

    @Test
    void pageOutKeepsTheProcessWorking() {
        var before = new byte[1 << 20];
        Arrays.fill(before, (byte) 7);
        IdleTrimmer.pageOut();
        assertEquals(7, before[before.length - 1], "the pages come back when touched");
        assertTrue(IdleTrimmer.cpu() > 0, "own CPU time is readable");
    }
}
