package cfucli.relay;

import datapotter.datahelper.Data;

@Data
public final class Settings extends Settings_A {
    String redisUrl;
    String restUrl;
    String restToken;
    String rendezvousUrl;
    String transportPreference = TransportPreference.AUTO.name();
    String defaultShell = Platform.defaultShell();
    Integer idleTimeoutMinutes = 15;
    Integer maxSessionHours = 4;
    Integer logRetentionDays = 14;
    Boolean recordOutput = Boolean.TRUE;
    String largeFileExchangeDir;
    Long largeFileThresholdBytes = 256L * 1024;
    Integer relayFileCapMb = 5;
    String wormholeMailboxUrl;
    String wormholeTransitRelay;
    String ownRelay;
    String relayPolicy = RelayPolicy.AUTO.name();
    Boolean lanDirect = Boolean.TRUE;
    Boolean warren = Boolean.TRUE;
    Boolean hideIp = Boolean.FALSE;
    String identityName;
    Boolean presenceAvailable = Boolean.FALSE;
    Double terminalFontSize = 13.5;
    /** How many agentic exchanges the window shows as tabs per connection; all are kept regardless. */
    Integer agenticTabs = 100;
    String appJar;
}
