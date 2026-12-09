package cfucli.node;

import module java.base;
import leasegate.core.IdleTrim;

/** Gives memory back while this process sits idle, in two stages (javafanboys resident-apps-memory.md): after 15 quiet
 *  seconds the working set is paged out, which is nearly free and comes back in milliseconds when needed; after two
 *  quiet minutes a full collection first (with Serial it also shrinks the heap), then the page-out. Once per quiet
 *  stretch. Quiet is this process's own CPU time, so its background work (a transfer, a session, a knock) counts as
 *  activity and a window's status call every few seconds does not.
 *  <p>
 *  A heap that a burst has grown (Serial promotes a 64 MiB passphrase check into the old generation and expands it
 *  rather than collect) is collected already at the first stage: paging dead objects out would keep them committed. */
public final class IdleTrimmer {

    static final Duration CHECK = Duration.ofSeconds(5), PAGE_OUT = Duration.ofSeconds(15), COLLECT = Duration.ofMinutes(2);
    /** More CPU than this between two checks (2% of one core) is work. */
    static final Duration BUSY = Duration.ofMillis(100);
    /** A committed heap above this has grown in a burst; the live heap of a node or window is 10-30 MB. */
    static final long GROWN = 96L << 20;
    static final AtomicBoolean STARTED = new AtomicBoolean();

    /** Once per process; the node and the window may both ask. */
    public static void start() {
        if (STARTED.compareAndSet(false, true)) Thread.ofPlatform().name("idle-trim").daemon().start(IdleTrimmer::watch);
    }

    static void watch() {
        var quietSince = System.nanoTime();
        var stage = 0;
        var cpu = cpu();
        while (true) {
            try {
                Thread.sleep(CHECK);
            } catch (InterruptedException e) {
                return;
            }
            if (cpu() - cpu > BUSY.toNanos()) {
                quietSince = System.nanoTime();
                stage = 0;
            }
            var quiet = System.nanoTime() - quietSince;
            if (stage == 0 && quiet >= PAGE_OUT.toNanos()) {
                if (Runtime.getRuntime().totalMemory() > GROWN) IdleTrim.trim();
                else pageOut();
                stage = 1;
            } else if (stage == 1 && quiet >= COLLECT.toNanos()) {
                IdleTrim.trim();
                stage = 2;
            }
            cpu = cpu(); // the trim's own CPU is not activity
        }
    }

    static long cpu() {
        return ProcessHandle.current().info().totalCpuDuration().map(Duration::toNanos).orElse(0L);
    }

    /** SetProcessWorkingSetSize(self, -1, -1): the pages stay committed and move out of RAM. Windows only. */
    static void pageOut() {
        if (EMPTY == null) return;
        try {
            var done = (int) EMPTY.invokeExact(MemorySegment.ofAddress(-1L), -1L, -1L); // -1: GetCurrentProcess()
        } catch (Throwable e) {
            // nothing to give back this time
        }
    }

    static final MethodHandle EMPTY = setProcessWorkingSetSize();

    static MethodHandle setProcessWorkingSetSize() {
        if (!cfucli.relay.Platform.isWindows()) return null;
        try {
            return Linker.nativeLinker().downcallHandle(
                    SymbolLookup.libraryLookup("kernel32.dll", Arena.global()).find("SetProcessWorkingSetSize").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
        } catch (RuntimeException | Error e) {
            return null;
        }
    }

    private IdleTrimmer() {}
}
