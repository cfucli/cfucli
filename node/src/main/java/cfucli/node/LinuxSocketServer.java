package cfucli.node;

import module java.base;
import leasegate.core.ConsumerServer;
import leasegate.core.win.PeerIdentity;
import static cfucli.node.LinuxLibc.*;
import static java.lang.foreign.ValueLayout.*;

/** The node's endpoint on Linux: a Unix socket in a folder only this user may enter, and the
 *  caller named by the kernel (SO_PEERCRED), never by its own word. A caller of another uid is
 *  refused even if the folder's permissions were loosened. Stopgap until leasegate PRP 0014 gives
 *  leasegate's own socket server a Linux branch; then this class and LinuxFdIo go. */
final class LinuxSocketServer implements ConsumerServer, AutoCloseable {

    final Path path;
    final int listenFd;
    final int myUid;

    LinuxSocketServer(Path path) {
        this.path = path;
        try (var a = Arena.ofConfined()) {
            var cap = capture(a);
            myUid = (int) getuid.invoke(cap);
            var dir = path.getParent();
            Files.createDirectories(dir);
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
            Files.deleteIfExists(path);
            listenFd = bindAndListen(a, path);
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (Throwable t) {
            throw unchecked(t);
        }
    }

    static int bindAndListen(Arena a, Path path) throws Throwable {
        var bytes = path.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length >= SUN_PATH_MAX) throw new IllegalStateException("socket path too long: " + path);
        var cap = capture(a);
        var fd = (int) socket.invoke(cap, AF_UNIX, SOCK_STREAM, 0);
        if (fd < 0) throw fail("socket", cap);
        var addr = a.allocate(SOCKADDR_UN_SIZE);
        addr.set(JAVA_SHORT, 0, (short) AF_UNIX);
        MemorySegment.copy(bytes, 0, addr, JAVA_BYTE, 2, bytes.length);
        if ((int) bind.invoke(cap, fd, addr, SOCKADDR_UN_SIZE) != 0 || (int) listen.invoke(cap, fd, 32) != 0) {
            var e = fail("bind/listen " + path, cap);
            close.invoke(cap, fd);
            throw e;
        }
        return fd;
    }

    @Override public Accepted accept() {
        while (true) {
            int fd;
            long pid;
            try (var a = Arena.ofConfined()) {
                var cap = capture(a);
                fd = (int) LinuxLibc.accept.invoke(cap, listenFd, MemorySegment.NULL, MemorySegment.NULL);
                if (fd < 0) {
                    if (errno(cap) == EINTR) continue;
                    throw fail("accept", cap);
                }
                var cred = a.allocate(UCRED_SIZE);
                var len = a.allocate(JAVA_INT);
                len.set(JAVA_INT, 0, UCRED_SIZE);
                if ((int) getsockopt.invoke(cap, fd, SOL_SOCKET, SO_PEERCRED, cred, len) != 0) {
                    System.err.println("[node] dropped a caller: SO_PEERCRED failed, errno " + errno(cap));
                    close.invoke(cap, fd);
                    continue;
                }
                pid = Integer.toUnsignedLong(cred.get(JAVA_INT, 0));
                var uid = cred.get(JAVA_INT, 4);
                if (uid != myUid) {
                    System.err.println("[node] refused a caller of uid " + uid + " (pid " + pid + ")");
                    close.invoke(cap, fd);
                    continue;
                }
            } catch (Throwable t) {
                throw unchecked(t);
            }
            try {
                return new Accepted(PeerIdentity.resolve(pid), new LinuxFdIo(fd));
            } catch (IllegalStateException gone) {
                new LinuxFdIo(fd).close();
            }
        }
    }

    @Override public void close() {
        try {
            close.invoke(capture(Arena.ofAuto()), listenFd);
            Files.deleteIfExists(path);
        } catch (Throwable ignored) {
        }
    }
}
