package cfucli.node;

import module java.base;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** run/home.lock decides who is the home's node (PRP 001C): two starts racing cannot both win, and the next one wins once
 *  the holder lets go. The holder dying is the operating system's business (it frees the lock); here the holder closes. */
class HomeLockTest {

    static String home;

    @BeforeAll
    static void scratch() throws IOException {
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createTempDirectory("home-lock-test").toString());
    }

    @AfterAll
    static void restore() {
        System.setProperty("user.home", home);
    }

    @Test
    void twoThreadsRaceAndExactlyOneWins() throws Exception {
        var start = new CountDownLatch(1);
        var won = new ConcurrentLinkedQueue<HomeLock>();
        var lost = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(8);
        var done = new ArrayList<Future<?>>();
        for (var i = 0; i < 8; i++) done.add(pool.submit(() -> {
            start.await();
            try {
                won.add(HomeLock.take("race"));
            } catch (HomeLock.Held held) {
                lost.incrementAndGet();
            }
            return null;
        }));
        start.countDown();
        for (var f : done) f.get(20, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, won.size(), "one holder");
        assertEquals(7, lost.get());
        won.peek().close();
        try (var again = HomeLock.take("race")) {
            assertNotNull(again, "free again once the holder closed");
        }
    }

    @Test
    void theDefaultNodeAndANamedOneDoNotWaitOnEachOther() {
        try (var a = HomeLock.take("default"); var b = HomeLock.take("default-2")) {
            assertEquals("home.lock", HomeLock.file("default").getFileName().toString());
            assertEquals("home-default-2.lock", HomeLock.file("default-2").getFileName().toString());
            assertNotNull(a);
            assertNotNull(b);
            assertThrows(HomeLock.Held.class, () -> HomeLock.take("default"));
        }
    }

    /** Review L1: the one refused says who holds the lock (pid and program), read past the locked byte. */
    @Test
    void aRefusedStartNamesTheHolder() {
        try (var a = HomeLock.take("who")) {
            var e = assertThrows(HomeLock.Held.class, () -> HomeLock.take("who"));
            assertTrue(e.getMessage().contains("held by pid " + ProcessHandle.current().pid()), e.getMessage());
            // the file itself, as another process would find it
            assertTrue(HomeLock.holder(HomeLock.file("who")).contains("pid " + ProcessHandle.current().pid()));
        }
    }
}
