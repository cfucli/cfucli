package cfucli.node;

import module java.base;

final class FileAttach {

    /** Fail in three seconds with the reason, rather than in five minutes with nothing.
     *  <p>
     *  Measured: a put issued against a windowed host that had not yet approved the connection sat
     *  for its full timeout and printed nothing, because the frames were going into a session the
     *  host had not attached to. The short wait is there because a viewer that has only just joined
     *  is legitimately a moment away from hearing the host's first STATE. */
    static void require(FileEnd end) {
        var deadline = System.nanoTime() + FileMover.ATTACH_WAIT.toNanos();
        while (!end.attached()) {
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("the far end has not joined this session yet - if it is running the"
                        + " window, someone there has to approve the connection first. 'status' says which it is.");
            }
            HostSession.sleep(Duration.ofMillis(100));
        }
    }

    private FileAttach() {}
}
