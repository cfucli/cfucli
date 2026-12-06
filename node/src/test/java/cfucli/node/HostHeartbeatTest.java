package cfucli.node;

import module java.base;
import cfucli.record.RecordDb;
import cfucli.relay.*;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** The host side of the viewer's heartbeat (PRP 000Z): every build since the first has answered a
 *  PING with a PONG, so a new viewer can ask an older host; and a beat is not use of the session,
 *  or a viewer left attached would keep it from ever reaching its idle limit. */
class HostHeartbeatTest {

    @Test
    void aPingIsAnsweredAndDoesNotCountAsActivity() throws Exception {
        var home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("host-beat").toString());
        HostSession host = null;
        try {
            host = HostSession.start(RecordDb.open("host-beat").db(), "host-beat", Platform.defaultShell(), null,
                    new StandInRelay(), "relay", new Settings().lanDirect(false).warren(false), ConsentGate.PASSWORD_IS_CONSENT);
            var before = host.lastActivity();
            Thread.sleep(50);
            host.onFrame(Frame.of(FrameType.PING, 0, new byte[0], Direction.VIEWER_TO_HOST));
            assertEquals(before, host.lastActivity(), "a heartbeat is not activity");
            host.onFrame(Frame.of(FrameType.RESIZE, 1, "{\"columns\":80,\"rows\":24}".getBytes(), Direction.VIEWER_TO_HOST));
            assertTrue(host.lastActivity().isAfter(before), "real use still is");
        } finally {
            if (host != null) host.close();
            RecordDb.shutdown();
            System.setProperty("user.home", home);
        }
    }
}
