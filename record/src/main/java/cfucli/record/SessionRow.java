package cfucli.record;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One session: who started it, on what, over which transport, and how it ended. */
public final class SessionRow {

    String sessionId, role, hostName, shell, transport, endReason;
    Long startedAt, endedAt;

    public String sessionId() { return sessionId; }
    public String role() { return role; }
    public String hostName() { return hostName; }
    public String shell() { return shell; }
    public String transport() { return transport; }
    public Long startedAt() { return startedAt; }
    public Long endedAt() { return endedAt; }
    public String endReason() { return endReason; }

    public SessionRow sessionId(String v) { sessionId = v; return this; }
    public SessionRow role(String v) { role = v; return this; }
    public SessionRow hostName(String v) { hostName = v; return this; }
    public SessionRow shell(String v) { shell = v; return this; }
    public SessionRow transport(String v) { transport = v; return this; }
    public SessionRow startedAt(Long v) { startedAt = v; return this; }
    public SessionRow endedAt(Long v) { endedAt = v; return this; }
    public SessionRow endReason(String v) { endReason = v; return this; }

    ObjectNode toJson() {
        var n = Store.obj();
        Store.put(n, "sessionId", sessionId);
        Store.put(n, "role", role);
        Store.put(n, "hostName", hostName);
        Store.put(n, "shell", shell);
        Store.put(n, "transport", transport);
        Store.put(n, "startedAt", startedAt);
        Store.put(n, "endedAt", endedAt);
        Store.put(n, "endReason", endReason);
        return n;
    }

    static SessionRow fromJson(JsonNode n) {
        return new SessionRow().sessionId(Store.str(n, "sessionId")).role(Store.str(n, "role"))
                .hostName(Store.str(n, "hostName")).shell(Store.str(n, "shell"))
                .transport(Store.str(n, "transport")).startedAt(Store.lng(n, "startedAt"))
                .endedAt(Store.lng(n, "endedAt")).endReason(Store.str(n, "endReason"));
    }
}
