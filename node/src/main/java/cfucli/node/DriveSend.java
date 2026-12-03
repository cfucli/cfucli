package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.FrameType;
import static cfucli.node.FileWire.*;

/** Sending through the sender's own Google Drive: encrypt with a key made for this file, upload,
 *  share by link, hand the link and key to the far end over this session, wait for it to say it has
 *  the file, delete. Drive sees only ciphertext; the link alone opens nothing. Leftovers from a
 *  transfer that died half way are swept on the next Drive send. */
final class DriveSend {

    static void run(FileMover mover, String xferId, Path source, ObjectNode offer, long waitMs) {
        var id = (String) null;
        var token = (String) null;
        try {
            token = DriveAuth.accessToken();
            sweep(mover, token);
            var key = DriveCrypt.newKey();
            mover.end.note(xferId + " encrypting and uploading " + source.getFileName() + " to Google Drive");
            id = DriveApi.upload(token, "cfucli-" + xferId + ".cfd", source, key);
            DriveApi.share(token, id);
            var answer = new CompletableFuture<JsonNode>();
            var attempt = mover.attempts.start(xferId, answer);
            var o = offer.deepCopy().put(ROUTE, FileRoute.DRIVE).put(DRIVE_ID, id)
                    .put(DRIVE_KEY, Base64.getUrlEncoder().withoutPadding().encodeToString(key)).put(ATTEMPT, attempt);
            mover.end.send(FrameType.FILE_OFFER, bytes(o));
            var a = (JsonNode) WormholeSend.await(answer, waitMs, "the far end did not fetch it from Drive within " + waitMs / 1000 + "s");
            if (!Wire.bool(a, OK, false)) throw new IllegalStateException(Wire.str(a, ERROR, "the far end gave no reason"));
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            if (id != null) delete(mover, token, id);
        }
    }

    static void delete(FileMover mover, String token, String id) {
        try {
            DriveApi.delete(token, id);
        } catch (IOException | RuntimeException e) {
            mover.end.note("could not delete the transfer file from Drive (" + e.getMessage() + "); the next Drive send sweeps it");
        }
    }

    static void sweep(FileMover mover, String token) {
        try {
            var n = DriveApi.sweep(token);
            if (n > 0) mover.end.note("deleted " + n + " leftover transfer file(s) from Drive");
        } catch (IOException | RuntimeException e) {
            mover.end.note("could not sweep old transfer files from Drive: " + e.getMessage());
        }
    }

    private DriveSend() {}
}
