package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.ObjectMapper;
import cfucli.node.NodeInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** PRP 001C 3b: a node with several sessions is several rows, each addressed as node#session. */
class NodeScanRowsTest {

    static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void eachSessionOfANodeIsItsOwnRow() throws Exception {
        var status = JSON.readTree("""
                {"node":"default","transport":"x","host":null,"viewer":null,"sessions":[
                  {"role":"host","sessionId":"111111111","prettyId":"111-111-111","connected":true,"shell":"sh"},
                  {"role":"viewer","sessionId":"222222222","usable":true,"state":"CONNECTED","hostName":"far"}]}""");
        var rows = NodeScan.rows(info(), status);
        assertEquals(2, rows.size());
        assertEquals("default#111111111", rows.get(0).connId());
        assertEquals("host", rows.get(0).role());
        assertEquals("default#222222222", rows.get(1).connId());
        assertEquals("viewer", rows.get(1).role());
        assertEquals("default", rows.get(1).node());
    }

    @Test
    void aNodeWithNoSessionIsOneIdleRowNamedByTheNode() throws Exception {
        var rows = NodeScan.rows(info(), JSON.readTree("{\"node\":\"default\",\"sessions\":[],\"host\":null,\"viewer\":null}"));
        assertEquals(1, rows.size());
        assertEquals("default", rows.getFirst().connId());
        assertEquals("idle", rows.getFirst().role());
    }

    @Test
    void anOlderNodeWithoutASessionsListIsStillOneRow() throws Exception {
        var rows = NodeScan.rows(info(), JSON.readTree("{\"node\":\"default\",\"host\":{\"sessionId\":\"333333333\",\"shell\":\"sh\"},\"viewer\":null}"));
        assertEquals(1, rows.size());
        assertEquals("host", rows.getFirst().role());
        assertEquals("default", rows.getFirst().connId());
    }

    static NodeInfo info() {
        return new NodeInfo("default", 1, 1L, 0L, "e", 0L);
    }
}
