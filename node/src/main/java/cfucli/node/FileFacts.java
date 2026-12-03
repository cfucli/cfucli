package cfucli.node;

import cfucli.relay.RelayCap;
import cfucli.relay.SettingsStore;

/** Gathers {@link RouteFacts} on the sending end, from its settings and what it knows of the link. */
final class FileFacts {

    static RouteFacts of(FileEnd end, boolean receiverShared) {
        var s = end.settings();
        var t = s == null ? null : s.largeFileThresholdBytes();
        return new RouteFacts().sameMachine(end.sameMachine()).directLink(end.directLink())
                .senderShared(FileStage.available(s)).receiverShared(receiverShared)
                .wormhole(WormholeSetup.enabled(s)).driveMissing(DriveAuth.missing())
                .threshold(t == null || t <= 0 ? FileRoute.DEFAULT_THRESHOLD : t)
                .relayCap(RelayCap.bytes(SettingsStore.load()));
    }

    private FileFacts() {}
}
