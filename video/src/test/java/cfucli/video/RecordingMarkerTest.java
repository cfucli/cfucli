package cfucli.video;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Audit L6 (PRP 0016): the folder of recording markers is used only when it is a real folder of this user that
 *  nobody else can write to; one another user made first, or a link, is not. POSIX only; skipped on Windows. */
class RecordingMarkerTest {

    @Test
    void aSharedFolderIsTrustedOnlyWhenOursAndPrivate() throws IOException {
        assumeTrue(RecordingMarker.POSIX);
        var base = Files.createTempDirectory("marker-test");
        var mine = Files.createDirectory(base.resolve("mine"), java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
        assertTrue(RecordingMarker.trusted(mine));
        var loose = Files.createDirectory(base.resolve("loose"));
        Files.setPosixFilePermissions(loose, java.nio.file.attribute.PosixFilePermissions.fromString("rwxrwxrwx"));
        assertFalse(RecordingMarker.trusted(loose), "writable by others");
        var link = Files.createSymbolicLink(base.resolve("link"), mine);
        assertFalse(RecordingMarker.trusted(link), "a link to somewhere else");
        assertFalse(RecordingMarker.trusted(base.resolve("absent")));
    }

}
