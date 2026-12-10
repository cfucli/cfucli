package cfucli.node;

import module java.base;
import jdk.net.ExtendedSocketOptions;
import leasegate.transport.LeaseDeniedException;
import leasegate.transport.LeasePlatform;
import leasegate.transport.Links;
import leasegate.transport.posix.SocketChannelIo;
import leasegate.transport.win.PipeIo;

import static leasegate.transport.win.Kernel32.*;
import static leasegate.transport.win.Win32.*;

/** Opens a node's endpoint and checks, before a byte is sent, that the process at the other end is
 *  the node this user started (PRP 000W, item 44). Another user could otherwise create the pipe or
 *  socket of a node that is not running and read what the cli sends, a passphrase among it. On
 *  Windows the pipe's server must be the pid in the node file, run as this user, and started when the
 *  node file says; on macOS and Linux the socket's peer must run as this user. Stopgap until
 *  leasegate's clients check their server themselves (leasegate PRP 0015). */
final class NodePeer {

    /** The process each node file named when this process last reached that node (re-audit 2, R2-2). A node file
     *  rewritten to name another process while that one still runs is refused, so the passphrase a window sends (an
     *  unlock, a proof) never goes to a program that only rewrote the file. A node that ended is replaced freely. */
    static final Map<String, NodeInfo> KNOWN = new ConcurrentHashMap<>();

    static Links.Duplex connect(NodeInfo info) {
        var key = NodeInfo.path(info.node()).toString();
        var known = KNOWN.get(key);
        if (known != null && known.pid() != info.pid() && alive(known))
            throw refused(info, "its node file now names pid " + info.pid() + ", while pid " + known.pid()
                    + ", which this process reached as that node, still runs");
        var link = LeasePlatform.WINDOWS ? pipe(info) : socket(info);
        KNOWN.put(key, info);
        return link;
    }

    static boolean alive(NodeInfo n) {
        return ProcessHandle.of(n.pid()).filter(ProcessHandle::isAlive)
                .map(h -> n.processStart() == 0 || h.info().startInstant().map(Instant::toEpochMilli).orElse(-1L) == n.processStart())
                .orElse(false);
    }

    /** Why the process serving the endpoint is not the node of the node file; empty when it is. */
    static Optional<String> problem(NodeInfo info, long pid, Optional<String> user, Optional<Instant> started) {
        if (pid != info.pid()) return Optional.of("it is served by pid " + pid + ", not by the node's pid " + info.pid());
        var me = ProcessHandle.current().info().user();
        if (me.isEmpty() || !me.equals(user)) return Optional.of("pid " + pid + " does not run as this user");
        if (info.processStart() != 0 && started.map(Instant::toEpochMilli).orElse(-1L) != info.processStart())
            return Optional.of("pid " + pid + " is not the process that wrote the node file (it started at another time)");
        return Optional.empty();
    }

    static RuntimeException refused(NodeInfo info, String why) {
        return new NodeException("refused to talk to node '" + info.node() + "': " + why + ". Nothing was sent to it."
                + " Run 'cfucli node start' to start the real node, or end that process.");
    }

    static PipeIo pipe(NodeInfo info) {
        var path = LeasePlatform.pipePath(info.endpoint());
        var handle = open(path);
        try {
            var pid = PipeServerPid.of(handle);
            var server = ProcessHandle.of(pid).map(ProcessHandle::info);
            var bad = problem(info, pid, server.flatMap(ProcessHandle.Info::user), server.flatMap(ProcessHandle.Info::startInstant));
            if (bad.isPresent()) throw refused(info, bad.get());
            return new PipeIo(handle);
        } catch (RuntimeException e) {
            close(handle);
            throw e;
        }
    }

    /** As leasegate's PipeClient.open: "not found" or "busy" between pipe instances is retried briefly. */
    static MemorySegment open(String path) {
        var deadline = System.currentTimeMillis() + 3000;
        try (var scratch = Arena.ofConfined()) {
            var capture = newCaptureSegment(scratch);
            var name = scratch.allocateFrom(path, StandardCharsets.UTF_16LE);
            while (true) {
                var handle = (MemorySegment) CreateFileW.invoke(capture, name, GENERIC_READ | GENERIC_WRITE, 0,
                        MemorySegment.NULL, OPEN_EXISTING, FILE_FLAG_OVERLAPPED, MemorySegment.NULL);
                if (!isInvalid(handle)) return handle;
                var code = lastErrorFrom(capture);
                if ((code != 2 && code != 231) || System.currentTimeMillis() > deadline)
                    throw new LeaseDeniedException(CfuRules.PRODUCT + " is not running (no pipe " + path + ")",
                            "start " + CfuRules.PRODUCT + ". " + lastError("CreateFileW(" + path + ")", capture).getMessage());
                Thread.sleep(40);
            }
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("cannot open " + path + ": " + t, t);
        }
    }

    static void close(MemorySegment handle) {
        try {
            CloseHandle.invoke(handle);
        } catch (Throwable ignored) {
        }
    }

    static SocketChannelIo socket(NodeInfo info) {
        var path = Path.of(info.endpoint());
        if (!Files.exists(path))
            throw new LeaseDeniedException(CfuRules.PRODUCT + " is not running (no socket " + path + ")", "start " + CfuRules.PRODUCT);
        SocketChannel ch;
        try {
            ch = SocketChannel.open(UnixDomainSocketAddress.of(path));
        } catch (IOException e) {
            throw new LeaseDeniedException(CfuRules.PRODUCT + " is not running (socket " + path + " refused: " + e.getMessage() + ")",
                    "start " + CfuRules.PRODUCT);
        }
        try {
            var peer = ch.getOption(ExtendedSocketOptions.SO_PEERCRED).user();
            var me = path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
            if (!peer.equals(me)) throw refused(info, "its socket is served by " + peer.getName() + ", not by this user");
            return new SocketChannelIo(ch);
        } catch (IOException | RuntimeException e) {
            try {
                ch.close();
            } catch (IOException ignored) {
            }
            throw e instanceof RuntimeException r ? r : new IllegalStateException("cannot check who serves " + path + ": " + e.getMessage(), e);
        }
    }

    private NodePeer() {}
}
