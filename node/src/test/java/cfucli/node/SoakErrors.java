package cfucli.node;

import module java.base;
import cfucli.record.*;

/** Prints the error and control events a soak node recorded, from its scratch home's record database. Arg: node name. */
public final class SoakErrors {

    public static void main(String[] a) {
        ScratchHome.require();
        var db = RecordDb.open(a[0]).db();
        for (var s : SessionQueries.sessions(db, 10)) {
            System.out.println("session " + s);
            for (var e : SessionQueries.scanEvents(db, s.getSessionId(), null, null, List.of(Streams.ERROR, Streams.CONTROL))) {
                if (Streams.ERROR.equals(e.getStream())) System.out.println("  " + Instant.ofEpochMilli(e.getTs()) + " " + e.getJobId() + " " + e.getText());
            }
        }
        RecordDb.shutdown();
    }
}
