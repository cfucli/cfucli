package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static cfucli.node.FileRoute.*;

class FileRouteTest {

    static final long MB = 1024 * 1024;

    RouteFacts facts() {
        return new RouteFacts().relayCap(5 * MB);
    }

    @Test
    void autoOrderIsWormholeDriveRelay() {
        var p = choose(AUTO, "a.bin", 2 * MB, facts());
        assertEquals(List.of(WORMHOLE, DRIVE, RELAY), p.candidates());
        assertEquals(WORMHOLE, p.route());
        assertTrue(p.why().startsWith("trying wormhole, then drive, then relay"), p.why());
    }

    @Test
    void autoOverCapDropsRelayAndSaysWhy() {
        var p = choose(AUTO, "big.iso", 1024 * MB, facts());
        assertEquals(List.of(WORMHOLE, DRIVE), p.candidates());
        assertTrue(p.why().contains("over its 5.0M cap"), p.why());
    }

    @Test
    void autoWithoutDriveSkipsItWithTheReason() {
        var p = choose(AUTO, "a.bin", 2 * MB, facts().driveMissing("Google Drive is not connected on this machine"));
        assertEquals(List.of(WORMHOLE, RELAY), p.candidates());
        assertTrue(p.why().contains("Drive: Google Drive is not connected"), p.why());
    }

    @Test
    void autoNothingLeftRefusesWithEveryReason() {
        var e = assertThrows(IllegalArgumentException.class, () ->
                choose(AUTO, "big.iso", 50 * MB, facts().wormhole(false).driveMissing("not connected")));
        assertTrue(e.getMessage().contains("wormhole is switched off"));
        assertTrue(e.getMessage().contains("Drive: not connected"));
        assertTrue(e.getMessage().contains("over its 5.0M cap"));
    }

    @Test
    void smallFilesAlsoTryWormholeFirstAndLanAndSameMachineWin() {
        assertEquals(List.of(WORMHOLE, DRIVE, RELAY), choose(AUTO, "s.txt", 1000, facts()).candidates());
        assertEquals(DIRECT, choose(AUTO, "a", 100 * MB, facts().directLink(true)).route());
        assertEquals(SAME_MACHINE, choose(AUTO, "a", 100 * MB, facts().sameMachine(true)).route());
    }

    @Test
    void sharedFolderReplacesTheRelayWhenBothHaveOne() {
        var p = choose(AUTO, "a.bin", 50 * MB, facts().senderShared(true).receiverShared(true));
        assertEquals(List.of(WORMHOLE, DRIVE, SHARED), p.candidates());
    }

    @Test
    void forcedRoutes() {
        assertEquals(List.of(WORMHOLE), choose(WORMHOLE, "a", 9 * MB, facts()).candidates());
        assertEquals(List.of(DRIVE), choose("Drive", "a", 9 * MB, facts()).candidates());
        assertEquals(List.of(RELAY), choose(RELAY, "a", 5 * MB, facts()).candidates());
        assertEquals(RELAY, choose(RELAY, "a", 1000, facts()).route());
        var cap = assertThrows(IllegalArgumentException.class, () -> choose(RELAY, "a.bin", 6 * MB, facts()));
        assertTrue(cap.getMessage().contains("over the relay's 5.0M cap"));
        var drive = assertThrows(IllegalArgumentException.class, () -> choose(DRIVE, "a", 1, facts().driveMissing("not connected")));
        assertEquals("--via drive, but not connected", drive.getMessage());
        assertThrows(IllegalArgumentException.class, () -> choose("ftp", "a", 1, facts()));
    }

    @Test
    void relayCapSetting() {
        var s = new cfucli.relay.Settings();
        assertEquals(5, cfucli.relay.RelayCap.mb(s));
        assertEquals(20, cfucli.relay.RelayCap.mb(s.relayFileCapMb(50)));
        assertNull(cfucli.relay.RelayCap.refusal(20));
        assertTrue(cfucli.relay.RelayCap.refusal(21).contains("hard maximum of 20 MB"));
    }
}
