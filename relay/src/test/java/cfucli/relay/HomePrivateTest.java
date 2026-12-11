package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Audit M6 (PRP 0016): the cfucli home and its folders are owner-only on macOS and Linux, including a home an
 *  older cfucli made with the default umask. POSIX file systems only; skipped on Windows. */
class HomePrivateTest {

    @Test
    void homeAndSubfoldersAreOwnerOnlyEvenWhenMadeLoose() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        var saved = System.getProperty("user.home");
        try {
            var user = Files.createTempDirectory("home-private-test");
            System.setProperty("user.home", user.toString());
            var old = Files.createDirectories(user.resolve("cfucli").resolve("records"));
            Files.setPosixFilePermissions(user.resolve("cfucli"), PosixFilePermissions.fromString("rwxr-xr-x"));
            Files.setPosixFilePermissions(old, PosixFilePermissions.fromString("rwxr-xr-x"));
            assertEquals(user.resolve("cfucli"), Home.dir());
            Home.subdir("records");
            Home.subdir("run");
            var owner = PosixFilePermissions.fromString("rwx------");
            assertEquals(owner, Files.getPosixFilePermissions(user.resolve("cfucli")));
            assertEquals(owner, Files.getPosixFilePermissions(user.resolve("cfucli/records")));
            assertEquals(owner, Files.getPosixFilePermissions(user.resolve("cfucli/run")));
        } finally {
            System.setProperty("user.home", saved);
        }
    }
}
