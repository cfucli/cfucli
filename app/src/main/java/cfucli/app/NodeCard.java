package cfucli.app;

import datapotter.datahelper.Data;

/** One row of the manager: a node running on this machine and what it is doing.
 *  <p>
 *  {@code role} distinguishes the four states that must never be collapsed into an empty list -
 *  hosting, viewing, running but idle, and running but not answering. A manager that shows a
 *  silent node as absent is the failure this whole tool was built to stop happening. */
@Data
public final class NodeCard extends NodeCard_A {
    String node;
    Integer port;
    Long pid;
    Boolean hasWindow;
    Boolean windowVisible;
    String role;
    String sessionId;
    String prettyId;
    Boolean connected;
    Boolean locked;
    Boolean viewOnly;
    String shell;
    String transport;
    String detail;
    /** A viewer whose host path has gone quiet: false, and for how many seconds nothing was heard. */
    Boolean pathAnswering;
    Long quietSeconds;
    /** This node is recording this machine's screen (PRP 001A). */
    Boolean recording;
    /** A viewer: the host records its own screen, to this file there. */
    String farRecording;
    /** A viewer not let in yet: "waiting for <host> to let you in", or "<host> did not let you in" (D14); null once in. */
    String admission;
    /** What a window addresses this row by: "node#session" for a session of a node, the node name for a node with none. */
    String conn;

    public String connId() {
        return conn != null ? conn : node;
    }
}
