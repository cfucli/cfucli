package cfucli.node;

import cfucli.relay.Knock;
import cfucli.relay.RelayTransport;

/** A knock that followed a connect request, held until the person at the approver decides (audit N3). */
record ArrivedKnock(RelayTransport transport, String box, Knock.Opened knock, Pinned pinned) {

    String from() {
        return knock.from();
    }
}
