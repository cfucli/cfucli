package cfucli.node;

import module java.base;
import datapotter.datahelper.Data;

/** The routes a file will try, in order, and the sentence a person is told about it. {@code route}
 *  is the one being tried now; {@code candidates} are the rest of the order, so a failed wormhole
 *  can fall through to Drive and then the relay without anyone choosing again. */
@Data
public final class FilePlan extends FilePlan_A {

    String route;
    String why;
    Long size = 0L;
    Integer chunks = 0;
    Integer chunkBytes = FileWire.CHUNK_BYTES_DEFAULT;
    List<String> candidates = new ArrayList<>();

    public boolean relay() {
        return FileRoute.RELAY.equals(route);
    }

    public boolean direct() {
        return FileRoute.DIRECT.equals(route);
    }

    public boolean shared() {
        return FileRoute.SHARED.equals(route);
    }

    public boolean sameMachine() {
        return FileRoute.SAME_MACHINE.equals(route);
    }

    /** Chunks of {@code bytes} instead, for a link that wants another size than the route's default. */
    public FilePlan rechunk(int bytes) {
        chunkBytes = bytes;
        chunks = (int) Math.max(1, (size + bytes - 1) / bytes);
        return this;
    }

    /** This plan with another route of its order as the current one, chunked for it. */
    public FilePlan as(String next) {
        var bytes = FileRoute.DIRECT.equals(next) ? FileWire.CHUNK_BYTES_DIRECT : FileWire.CHUNK_BYTES_DEFAULT;
        var chunked = FileRoute.RELAY.equals(next) || FileRoute.DIRECT.equals(next);
        return new FilePlan().route(next).why(why).size(size).chunkBytes(bytes).candidates(candidates)
                .chunks(chunked ? (int) Math.max(1, (size + bytes - 1) / bytes) : 0);
    }
}
