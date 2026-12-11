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
    /** What this machine is called to the people who pinned its key: a code name is fine. Empty: no name is published. */
    String machineLabel;
    /** Whether contacts see this person's name and Google picture beside the machine (the heartbeat carries them). */
    Boolean shareProfile = Boolean.TRUE;
    Boolean presenceAvailable = Boolean.FALSE;
    /** The person chose to go on without signing in (Upstash or an own relay set): the window stops suggesting it. */
    Boolean signInWaived = Boolean.FALSE;
    Double terminalFontSize = 13.5;
    /** How many agentic exchanges the window shows as tabs per connection; all are kept regardless. */
    Integer agenticTabs = 100;
    /** The length of the last approval the person gave an AI agent (minutes): the next trust window offers it again. */
    Integer trustMinutes;
    String appJar;
    /** auto (default) or never: never starts a headless node even where there is a desktop (a server). */
    String app;
}
