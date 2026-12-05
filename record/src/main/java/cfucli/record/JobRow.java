package cfucli.record;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One command run through {@code exec}. This is the high-level index: what ran, who asked for it,
 *  how long it took, how much it produced and how it ended - enough to decide where to look
 *  without reading a byte of the output itself. */
public final class JobRow {

    String jobId, sessionId, command, workingDir, origin, state;
    Long startedAt, endedAt, stdoutBytes, stderrBytes;
    Integer exitCode;

    public String jobId() { return jobId; }
    public String sessionId() { return sessionId; }
    public String command() { return command; }
    public String workingDir() { return workingDir; }
    public String origin() { return origin; }
    public Long startedAt() { return startedAt; }
    public Long endedAt() { return endedAt; }
    public Integer exitCode() { return exitCode; }
    public Long stdoutBytes() { return stdoutBytes; }
    public Long stderrBytes() { return stderrBytes; }
    public String state() { return state; }

    public JobRow jobId(String v) { jobId = v; return this; }
    public JobRow sessionId(String v) { sessionId = v; return this; }
    public JobRow command(String v) { command = v; return this; }
    public JobRow workingDir(String v) { workingDir = v; return this; }
    public JobRow origin(String v) { origin = v; return this; }
    public JobRow startedAt(Long v) { startedAt = v; return this; }
    public JobRow endedAt(Long v) { endedAt = v; return this; }
    public JobRow exitCode(Integer v) { exitCode = v; return this; }
    public JobRow stdoutBytes(Long v) { stdoutBytes = v; return this; }
    public JobRow stderrBytes(Long v) { stderrBytes = v; return this; }
    public JobRow state(String v) { state = v; return this; }

    public Long durationMillis() {
        return startedAt == null || endedAt == null ? null : endedAt - startedAt;
    }

    ObjectNode toJson() {
        var n = Store.obj();
        Store.put(n, "jobId", jobId);
        Store.put(n, "sessionId", sessionId);
        Store.put(n, "command", command);
        Store.put(n, "workingDir", workingDir);
        Store.put(n, "origin", origin);
        Store.put(n, "startedAt", startedAt);
        Store.put(n, "endedAt", endedAt);
        Store.put(n, "exitCode", exitCode);
        Store.put(n, "stdoutBytes", stdoutBytes);
        Store.put(n, "stderrBytes", stderrBytes);
        Store.put(n, "state", state);
        return n;
    }

    static JobRow fromJson(JsonNode n) {
        return new JobRow().jobId(Store.str(n, "jobId")).sessionId(Store.str(n, "sessionId"))
                .command(Store.str(n, "command")).workingDir(Store.str(n, "workingDir"))
                .origin(Store.str(n, "origin")).startedAt(Store.lng(n, "startedAt")).endedAt(Store.lng(n, "endedAt"))
                .exitCode(Store.integer(n, "exitCode")).stdoutBytes(Store.lng(n, "stdoutBytes"))
                .stderrBytes(Store.lng(n, "stderrBytes")).state(Store.str(n, "state"));
    }
}
