package cfucli.node;

import datapotter.datahelper.Data;

/** What the sending end knows when it picks a route. */
@Data
public final class RouteFacts extends RouteFacts_A {
    Boolean sameMachine = false;
    Boolean directLink = false;
    Boolean senderShared = false;
    Boolean receiverShared = false;
    Boolean wormhole = true;
    String driveMissing;
    Long threshold = FileRoute.DEFAULT_THRESHOLD;
    Long relayCap = 5L * 1024 * 1024;

    public boolean bothShared() {
        return senderShared && receiverShared;
    }

    public boolean drive() {
        return driveMissing == null;
    }
}
