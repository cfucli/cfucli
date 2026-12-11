package cfucli.app;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import cfucli.node.NodeLink;
import cfucli.node.NodeService;
import cfucli.node.Wire;

/** The window's way to the node that lives in its own process: the verb goes straight to the node's dispatch, not
 *  over the pipe, so the window needs no "trusted window" standing, no approver link and no passphrase to be let in.
 *  <p>
 *  It is for UI code only. Nothing a remote caller controls reaches it: a cli, an agent or a shell in a hosted
 *  session talks to the pipe, where NodeGate decides, and a hosted shell is a child of this process but never this
 *  process. A node call on the FX thread would freeze every tab at once (an approval prompt waits on that thread
 *  too), so it is refused. */
public final class InProcessNode implements NodeLink {

    static final String FX_THREAD = "JavaFX Application Thread";

    final NodeService service;

    public InProcessNode(NodeService service) {
        this.service = service;
    }

    static boolean onFxThread() {
        return FX_THREAD.equals(Thread.currentThread().getName());
    }

    @Override
    public JsonNode call(String verb, Map<String, Object> args, Duration timeout) {
        if (onFxThread()) throw new IllegalStateException("a node call must not run on the FX thread: " + verb);
        return service.dispatch(verb, Wire.request(verb, args).get("args"));
    }
}
