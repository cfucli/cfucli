package cfucli.relay;

import datapotter.datahelper.Data;

/** This person's relay month at a cfucli Worker, as {@code GET /v1/relay/usage} answers it (prp 000M02). */
@Data
public final class RelayUsage extends RelayUsage_A {
    String month;
    Long usedBytes;
    Long quotaBytes;
    Long leftBytes;
    String resetAt;
    Boolean busy;
    String refused;
}
