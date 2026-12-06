package cfucli.app;

import module java.base;
import cfucli.node.*;

/** A caller in its own process, for ApproverLinkHeadlessTest: {@code <node> call <verb>} prints
 *  the answer or the refusal; {@code <node> approver} tries to become the node's approver. */
public final class CallFromAnotherProcess {

    public static void main(String[] args) {
        try {
            if (args[1].equals("approver")) {
                var info = NodeInfo.read(args[0]).orElseThrow();
                try (var io = NodeEndpoint.connect(info.endpoint())) {
                    io.writeFrame(Wire.line(Wire.request("approver", Map.of())));
                    System.out.println("ANSWER " + io.readFrame());
                }
                return;
            }
            var r = new NodeClient(args[0]).onWaiting(w -> System.out.println("WAITING " + w))
                    .call(args[2], Map.of(), Duration.ofMinutes(2));
            System.out.println("OK " + Wire.line(r));
        } catch (RuntimeException e) {
            System.out.println("REFUSED " + e.getMessage());
        }
        System.exit(0);
    }

    private CallFromAnotherProcess() {}
}
