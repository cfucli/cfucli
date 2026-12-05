package cfucli.record;

import module java.base;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StoreTest {

    @TempDir Path dir;

    @Test
    void recordsQueriesAndForgets() throws Exception {
        var db = new Store(dir);
        var r = Recorder.open(db, "S1", "host", "pc", "cmd", "relay", true);
        r.output("host", "hello wor");
        r.output("host", "ld\r\nsecond line\n");
        r.input("viewer", "set PASSWORD=hunter2\n");
        r.startJob("J1", "dir", "C:\\", "viewer");
        r.jobOutput("J1", Streams.EXEC_STDOUT, "file.txt\n");
        r.finishJob("J1", 2, 9, 0, "done");
        r.end("closed");

        var sum = SessionQueries.summary(db, "S1");
        assertEquals(1, sum.jobs());
        assertEquals(1, sum.failedJobs());
        assertFalse(sum.live());
        assertEquals("closed", sum.endReason());
        assertEquals(1, SessionQueries.sessions(db, 10).size());

        var m = SessionGrep.grep(db, "S1", "hello world", Streams.ALL, 10, 1, false);
        assertEquals(1, m.size(), "a match across two events");
        assertEquals("second line", m.getFirst().after().getFirst());

        assertEquals(2, SessionQueries.job(db, "J1").orElseThrow().exitCode());
        assertEquals("file.txt\n", SessionQueries.jobEvents(db, "J1", null, 0).getFirst().text());
        assertEquals(1, SessionQueries.tail(db, "S1", List.of(Streams.INPUT), 5).size());
        assertTrue(SessionQueries.tail(db, "S1", List.of(Streams.INPUT), 5).getFirst().redacted());

        // a restart: the sequence continues, the job is found without this run's memory
        db.close();
        var again = new Store(dir);
        assertEquals(SessionQueries.nextSequence(db, "S1"), Recorder.open(again, "S1", "host", "pc", "cmd", "relay", true).seq.get());
        assertTrue(SessionQueries.job(again, "J1").isPresent());

        // the index is a cache
        Files.delete(dir.resolve("index.jsonl"));
        assertEquals(1, SessionQueries.sessions(again, 10).size());

        assertTrue(Retention.scrub(again, "S1") > 0);
        assertTrue(SessionQueries.scanEvents(again, "S1", null, null, null).stream().allMatch(e -> Redactor.MASK.equals(e.text())));
        assertEquals(2, SessionQueries.job(again, "J1").orElseThrow().exitCode(), "scrub keeps the jobs");

        assertTrue(Retention.forget(again, "S1") > 0);
        assertTrue(SessionQueries.sessions(again, 10).isEmpty());
        assertTrue(SessionQueries.job(again, "J1").isEmpty());
        again.close();
    }

    @Test
    void aTornLastLineIsSkipped() throws Exception {
        var db = new Store(dir);
        Recorder.open(db, "S2", "host", "pc", "cmd", "relay", true).output("host", "x\n");
        db.close();
        Files.writeString(dir.resolve("sessions/S2.jsonl"), "{\"t\":\"event\",\"seq\":9,\"te", StandardOpenOption.APPEND);
        assertEquals(1, SessionQueries.scanEvents(new Store(dir), "S2", null, null, List.of(Streams.OUTPUT)).size());
    }

    @Test
    void retentionKeepsLiveSessions() {
        var db = new Store(dir);
        db.putSession(new SessionRow().sessionId("old").startedAt(1L));
        db.putSession(new SessionRow().sessionId("live").startedAt(1L));
        assertEquals(1, Retention.forgetOlderThan(db, 1, Set.of("live")));
        assertEquals("live", SessionQueries.sessions(db, 10).getFirst().sessionId());
    }
}
