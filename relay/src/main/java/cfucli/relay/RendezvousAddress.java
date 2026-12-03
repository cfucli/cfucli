package cfucli.relay;

import datapotter.datahelper.Data;

/** Where the Cloudflare relay is, and which source said so - the source goes into the transport
 *  notes, because "why is it talking to that address" is the first question when it misbehaves. */
@Data
public final class RendezvousAddress extends RendezvousAddress_A {
    String url;
    String source;
}
