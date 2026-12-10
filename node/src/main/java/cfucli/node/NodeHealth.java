package cfucli.node;

import module java.base;

/** One line in the node log every ten minutes: heap, threads, handles. When handles or threads run high it also says
 *  which threads, grouped by name, so a burst like the 4,509 handles seen on 2026-12-09 can be explained afterwards:
 *  the attach API is off in every cfucli JVM, so jcmd cannot look from outside. A cheap handle count once a minute
 *  is the trigger; the thread list is taken only when a line is written. */
final class NodeHealth {

    static final Duration CHECK = Duration.ofMinutes(1), EVERY = Duration.ofMinutes(10);
    static final int MANY_HANDLES = 2_000, MANY_THREADS = 150;

    static void start() {
        Thread.ofPlatform().name("node-health").daemon().start(NodeHealth::watch);
    }

    static void watch() {
        var last = System.nanoTime() - EVERY.toNanos();
        var wasHigh = false;
        while (true) {
            try {
                Thread.sleep(CHECK);
            } catch (InterruptedException e) {
                return;
            }
            var handles = handles();
            var high = handles > MANY_HANDLES;
            var rising = high && !wasHigh;
            wasHigh = high;
            if (!rising && System.nanoTime() - last < EVERY.toNanos()) continue;
            var threads = Thread.getAllStackTraces().keySet();
            System.err.println(line(handles, threads, high || threads.size() > MANY_THREADS));
            last = System.nanoTime();
        }
    }

    static String line(long handles, Set<Thread> threads, boolean detail) {
        var rt = Runtime.getRuntime();
        var s = "[node] health " + LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + ": heap " + (rt.totalMemory() - rt.freeMemory() >> 20)
                + " of " + (rt.totalMemory() >> 20) + " MB, threads " + threads.size() + (handles < 0 ? "" : ", handles " + handles);
        if (!detail) return s;
        var groups = threads.stream().collect(Collectors.groupingBy(t -> t.getName().replaceAll("\\d+", "#"), Collectors.counting()));
        return s + " - most threads: " + groups.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
                .map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", "));
    }

    /** GetProcessHandleCount of this process on Windows; -1 elsewhere or when it cannot be read. */
    static long handles() {
        if (COUNT == null) return -1;
        try (var arena = Arena.ofConfined()) {
            var n = arena.allocate(ValueLayout.JAVA_INT);
            var ok = (int) COUNT.invokeExact(MemorySegment.ofAddress(-1L), n);
            return ok == 0 ? -1 : Integer.toUnsignedLong(n.get(ValueLayout.JAVA_INT, 0));
        } catch (Throwable e) {
            return -1;
        }
    }

    static final MethodHandle COUNT = getProcessHandleCount();

    static MethodHandle getProcessHandleCount() {
        if (!cfucli.relay.Platform.isWindows()) return null;
        try {
            return Linker.nativeLinker().downcallHandle(
                    SymbolLookup.libraryLookup("kernel32.dll", Arena.global()).find("GetProcessHandleCount").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        } catch (RuntimeException | Error e) {
            return null;
        }
    }

    private NodeHealth() {}
}
