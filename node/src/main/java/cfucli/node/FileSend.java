package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.node.ObjectNode;
import cfucli.relay.FrameType;
import static cfucli.node.FileWire.*;

/** The sending half, whichever end sends: a viewer pushing a file, or a host answering a get.
 *  <p>
 *  Walks the plan's routes in order. Wormhole and Drive report back, so a failure there falls
 *  through to the next route; a wormhole that broke after bytes moved is tried once more under a
 *  fresh code, which resumes from the receiver's part file. The relay, the shared folder, a direct
 *  link and same-machine are last in any order and end it. Runs off the frame thread, always. */
final class FileSend {

    static void run(FileMover mover, String xferId, Path source, String dest, FilePlan plan, boolean force, long waitMs) {
        var end = mover.end;
        var offer = offer(xferId, source, dest, plan, force, waitMs);
        var tried = new ArrayList<String>();
        for (var route : plan.candidates()) {
            var p = plan.as(route);
            if (FileRoute.DIRECT.equals(route)) p.rechunk(end.directChunkBytes());
            try {
                switch (route) {
                    case FileRoute.WORMHOLE -> wormhole(mover, xferId, source, offer, waitMs);
                    case FileRoute.DRIVE -> DriveSend.run(mover, xferId, source, offer, waitMs);
                    default -> { terminal(end, xferId, source, offer, p); return; }
                }
                return;
            } catch (RuntimeException e) {
                var why = e.getMessage() == null ? e.toString() : e.getMessage();
                tried.add(route + ": " + why);
                end.note(xferId + " " + route + " did not work (" + why + ")"
                         + (route.equals(plan.candidates().getLast()) ? "" : ", trying the next route"));
            }
        }
        throw new IllegalStateException(source.getFileName() + " could not be sent. Tried:"
                + String.join("", tried.stream().map(s -> System.lineSeparator() + "  - " + s).toList()));
    }

    static void wormhole(FileMover mover, String xferId, Path source, ObjectNode offer, long waitMs) {
        var moved = new AtomicBoolean();
        try {
            WormholeSend.run(mover, xferId, source, offer, waitMs, moved);
        } catch (RuntimeException e) {
            if (!moved.get()) throw e;
            mover.end.note(xferId + " wormhole broke mid-transfer (" + e.getMessage() + "), resuming under a fresh code");
            WormholeSend.run(mover, xferId, source, offer, waitMs, new AtomicBoolean());
        }
    }

    static ObjectNode offer(String xferId, Path source, String dest, FilePlan plan, boolean force, long waitMs) {
        var o = Wire.obj();
        o.put(XFER, xferId).put(NAME, source.getFileName().toString()).put(DEST, dest == null ? "" : dest)
                .put(SIZE, plan.size()).put(WHY, plan.why()).put(FORCE, force).put(WAIT_MS, waitMs).put(SHA, "");
        return o;
    }

    static void terminal(FileEnd end, String xferId, Path source, ObjectNode offer, FilePlan plan) {
        offer.put(ROUTE, plan.route()).put(CHUNKS, plan.chunks()).put(CHUNK_BYTES, plan.chunkBytes()).remove(ATTEMPT);
        if (plan.sameMachine()) {
            offer.put(SOURCE, source.toString());
            end.send(FrameType.FILE_OFFER, bytes(offer));
            return;
        }
        offer.put(SHA, FilePaths.sha256(source));
        if (plan.shared()) {
            stage(end, xferId, source, offer);
            return;
        }
        end.send(FrameType.FILE_OFFER, bytes(offer));
        chunks(end, xferId, source, plan);
    }

    static void stage(FileEnd end, String xferId, Path source, ObjectNode offer) {
        var root = FileStage.root(end.settings());
        if (root == null) {
            throw new IllegalStateException("no shared exchange folder is configured on this end -"
                    + " set largeFileExchangeDir in " + cfucli.relay.SettingsStore.path());
        }
        var name = source.getFileName().toString();
        var relative = FileStage.relative(xferId, name);
        FileStage.stage(root, relative, source);
        offer.put(RELATIVE, relative);
        end.send(FrameType.FILE_OFFER, bytes(offer));
        end.note("staged " + name + " in " + root.resolve(FileStage.DIR) + " - the far end is waiting for it to sync");
    }

    /** readNBytes rather than read: a short chunk would leave the receiver's count right and its file wrong. */
    static void chunks(FileEnd end, String xferId, Path source, FilePlan plan) {
        try (var in = new BufferedInputStream(Files.newInputStream(source), 1 << 16)) {
            var buf = new byte[plan.chunkBytes()];
            for (var i = 0; i < plan.chunks(); i++) {
                if (FileRoute.DIRECT.equals(plan.route())) {
                    end.awaitRoom();
                    if (!end.directLink()) {
                        throw new IllegalStateException("the direct link went away after " + i + " of " + plan.chunks()
                                + " chunks (the session is on the relay now) - send it again to choose another route");
                    }
                }
                var n = in.readNBytes(buf, 0, buf.length);
                var payload = n == buf.length ? buf : Arrays.copyOf(buf, Math.max(0, n));
                var c = Wire.obj();
                c.put(XFER, xferId).put(INDEX, i).put(DATA, Base64.getEncoder().encodeToString(payload));
                end.send(FrameType.FILE_CHUNK, bytes(c));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + source, e);
        }
    }

    private FileSend() {}
}
