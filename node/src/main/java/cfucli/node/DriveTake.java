package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import static cfucli.node.FileWire.*;

/** Receiving through Drive: download by link, decrypt into a part file beside the destination,
 *  rename into place. Any failure goes back as a fallback, so the sender tries its next route. */
final class DriveTake {

    static void run(FileMover mover, String xferId, int attempt, JsonNode offer, Path target, long size) {
        mover.workers.submit(() -> {
            var startedAt = System.currentTimeMillis();
            var temp = FilePaths.tempBeside(target);
            try {
                var key = Base64.getUrlDecoder().decode(Wire.str(offer, DRIVE_KEY, ""));
                try (var in = DriveApi.download(Wire.str(offer, DRIVE_ID, ""));
                     var out = new BufferedOutputStream(Files.newOutputStream(temp), 1 << 16)) {
                    DriveCrypt.open(new BufferedInputStream(in, 1 << 16), out, key, size);
                }
                FilePaths.place(temp, target);
                mover.complete(xferId, target, size, System.currentTimeMillis() - startedAt, FileRoute.DRIVE);
            } catch (Exception e) {
                FilePaths.deleteQuietly(temp);
                mover.fallback(xferId, attempt, FileRoute.DRIVE, e);
            }
        });
    }

    private DriveTake() {}
}
