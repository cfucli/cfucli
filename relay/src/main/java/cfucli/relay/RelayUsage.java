package cfucli.relay;

import datapotter.datahelper.Data;

/**
 * This person's relay day at a cfucli Worker, as {@code GET /v1/relay/usage} answers it (prp 000Y). {@code usedBytes} is
 * today's use, {@code quotaBytes} the person's share of today, {@code resetAt} the next 00:00 UTC. A Worker from before
 * the daily budget answers a month in the same fields and has no {@code period}.
 */
@Data
public final class RelayUsage extends RelayUsage_A {
    String period;
    String month;
    Long usedBytes;
    Long quotaBytes;
    Long leftBytes;
    String resetAt;
    Long poolBytes;
    Long poolUsedBytes;
    Long users;
    Boolean over;
    Boolean busy;
    String refused;
}
