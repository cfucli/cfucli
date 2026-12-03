package cfucli.node;

import module java.base;

/** Receiving a file by magic-wormhole, with the code the sender passed over this session.
 *  <p>
 *  It is received into the destination's own folder, so a broken transfer leaves the library's
 *  part file there and the sender's next attempt, under a fresh code, resumes from it. */
final class WormholeTake {

    static void run(FileMover mover, String xferId, int attempt, String code, Path target) {
        mover.workers.submit(() -> {
            var startedAt = System.currentTimeMillis();
            try {
                var dir = target.toAbsolutePath().getParent();
                var t = WormholeSetup.wormhole(mover.end.settings()).receive(code, dir, null);
                mover.take.running.put(xferId, t::cancel);
                var r = t.await();
                mover.take.running.remove(xferId);
                var got = r.path();
                if (!got.toAbsolutePath().equals(target.toAbsolutePath())) {
                    Files.move(got, target, StandardCopyOption.REPLACE_EXISTING);
                }
                mover.end.note(xferId + " wormhole connection: " + r.connection());
                mover.complete(xferId, target, r.bytes(), System.currentTimeMillis() - startedAt, FileRoute.WORMHOLE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                mover.take.running.remove(xferId);
            } catch (Exception e) {
                mover.take.running.remove(xferId);
                mover.fallback(xferId, attempt, FileRoute.WORMHOLE, e);
            }
        });
    }

    private WormholeTake() {}
}
