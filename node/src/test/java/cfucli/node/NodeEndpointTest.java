package cfucli.node;

import module java.base;
import leasegate.transport.LeasePlatform;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Audit L6: a home too deep for a socket path puts the socket in a shared folder, where another user could have made
 *  ours first. A link there is refused; our own folder is used. POSIX only. */
class NodeEndpointTest {

    @Test
    void aLinkInTheSharedFolderIsRefused() throws IOException {
        Assumptions.assumeFalse(LeasePlatform.WINDOWS, "sockets are POSIX");
        var base = Files.createTempDirectory("l6");
        var dir = base.resolve("cfucli-" + NodeEndpoint.tag());
        Files.createSymbolicLink(dir, Files.createTempDirectory("elsewhere"));
        assertThrows(IllegalStateException.class, () -> NodeEndpoint.shortDir(base));
        Files.delete(dir);
        Files.createDirectory(dir);
        assertEquals(dir, NodeEndpoint.shortDir(base), "a folder of this user is used");
    }
}
