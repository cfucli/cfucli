package cfucli.cli;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Review I4: `node stop` on the app ends the whole app, and says so. */
class NodeStopNoticeTest {

    @Test
    void stoppingTheAppsNodeSaysTheAppAndItsWindowsClose() {
        var text = NodeStopCmd.notice("default", true);
        assertTrue(text.contains("cfucli app") && text.contains("windows"), text);
        assertEquals("node 'x' stopping", NodeStopCmd.notice("x", false));
    }
}
