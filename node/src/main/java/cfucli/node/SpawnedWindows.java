package cfucli.node;

import module java.base;
import leasegate.core.win.PeerIdentity;

/** The windows a trusted window has just started itself (re-audit 1, N1 and N2). Right after starting one, the trusted
 *  window names it to its node, over its own trusted connection, by pid; the node notes that process's start time as
 *  the system reports it and checks that its parent is that trusted window. The new window is then handed the vault
 *  once, within a minute, when it asks: the system names the caller, so nothing secret travels and nothing can be
 *  stolen on the way (a one-time secret replaced this, and a fake node file in run/ received it). */
final class SpawnedWindows {

    static final Duration LIFE = Duration.ofMinutes(1);

    record Entry(Instant start, Instant until) {}

    final Map<Long, Entry> byPid = new ConcurrentHashMap<>();

    /** True when {@code pid} is a live child of {@code parent}, now noted for one handover. */
    boolean register(PeerIdentity parent, long pid) {
        var child = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
        var start = child.flatMap(h -> h.info().startInstant());
        if (start.isEmpty() || child.flatMap(ProcessHandle::parent).map(ProcessHandle::pid).orElse(-1L) != parent.pid()) return false;
        var now = Instant.now();
        byPid.values().removeIf(e -> now.isAfter(e.until()));
        byPid.put(pid, new Entry(start.get(), now.plus(LIFE)));
        return true;
    }

    /** True once for the process named here, the same one (pid and start time), within its minute; gone after that. */
    boolean redeem(PeerIdentity p) {
        var e = byPid.get(p.pid());
        if (e == null || p.startInstant().map(s -> !s.equals(e.start())).orElse(true)) return false;
        byPid.remove(p.pid());
        return Instant.now().isBefore(e.until());
    }
}
