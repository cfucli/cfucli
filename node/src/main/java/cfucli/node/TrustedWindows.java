package cfucli.node;

import module java.base;
import leasegate.core.ProcInfo;
import leasegate.core.win.PeerIdentity;

/** Window processes this node trusts for their whole life: each proved the passphrase itself (or
 *  was let in by a window already trusted). Bound to the exact process, its pid AND start time as
 *  the kernel reports them, never to an executable: the window runs as java plus a jar, and any
 *  other java must not ride on it. Its children are not covered either. */
final class TrustedWindows {

    record Entry(long pid, Instant start, String image, String commandLine) {}

    final Map<Long, Entry> byPid = new ConcurrentHashMap<>();

    void add(PeerIdentity p) {
        byPid.put(p.pid(), new Entry(p.pid(), p.startInstant().orElse(null), p.imagePath(),
                ProcInfo.commandLine(p.pid()).orElse("")));
    }

    /** A window the node that handed over the vault trusted: the same process (pid and start time)
     *  is trusted here too, if it is still running. */
    void vouched(long pid, String start) {
        ProcessHandle.of(pid).filter(ProcessHandle::isAlive).ifPresent(h -> {
            var s = h.info().startInstant();
            if (s.isPresent() && s.get().toString().equals(start))
                add(new PeerIdentity(pid, h.info().command().orElse("(unknown)"), s));
        });
    }

    boolean covers(PeerIdentity p) {
        var e = byPid.get(p.pid());
        if (e == null) return false;
        if (e.start() != null && p.startInstant().map(e.start()::equals).orElse(false)) return true;
        byPid.remove(p.pid());
        return false;
    }

    List<Entry> live() {
        byPid.values().removeIf(e -> ProcessHandle.of(e.pid()).filter(ProcessHandle::isAlive)
                .flatMap(h -> h.info().startInstant()).map(s -> !s.equals(e.start())).orElse(true));
        return List.copyOf(byPid.values());
    }

    void clear() {
        byPid.clear();
    }
}
