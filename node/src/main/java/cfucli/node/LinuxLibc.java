package cfucli.node;

import module java.base;
import static java.lang.foreign.ValueLayout.*;

/** The socket calls of Linux's libc that the node's endpoint needs. Stopgap until leasegate PRP
 *  0014: leasegate's own Libc is written for macOS and does not load on Linux. */
final class LinuxLibc {

    static final int AF_UNIX = 1, SOCK_STREAM = 1, SOL_SOCKET = 1, SO_PEERCRED = 17, SHUT_RDWR = 2, EINTR = 4,
            MSG_NOSIGNAL = 0x4000, SUN_PATH_MAX = 108, SOCKADDR_UN_SIZE = 110, UCRED_SIZE = 12;

    static final Linker LINKER = Linker.nativeLinker();
    static final StructLayout CAPTURE_LAYOUT = Linker.Option.captureStateLayout();
    static final VarHandle ERRNO = CAPTURE_LAYOUT.varHandle(MemoryLayout.PathElement.groupElement("errno"));

    static final MethodHandle
            socket = c("socket", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)),
            bind = c("bind", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT)),
            listen = c("listen", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT)),
            accept = c("accept", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS)),
            getsockopt = c("getsockopt", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS)),
            recv = c("recv", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT)),
            send = c("send", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG, JAVA_INT)),
            shutdown = c("shutdown", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT)),
            close = c("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
            getuid = c("getuid", FunctionDescriptor.of(JAVA_INT));

    static MethodHandle c(String name, FunctionDescriptor fd) {
        var symbol = LINKER.defaultLookup().find(name).orElseThrow(() -> new IllegalStateException("no " + name + " in libc"));
        return LINKER.downcallHandle(symbol, fd, Linker.Option.captureCallState("errno"));
    }

    static MemorySegment capture(Arena a) {
        return a.allocate(CAPTURE_LAYOUT);
    }

    static int errno(MemorySegment capture) {
        return (int) ERRNO.get(capture, 0L);
    }

    static IllegalStateException fail(String what, MemorySegment capture) {
        return new IllegalStateException(what + " failed: errno " + errno(capture));
    }

    static RuntimeException unchecked(Throwable t) {
        return t instanceof RuntimeException r ? r : new IllegalStateException(t);
    }

    private LinuxLibc() {}
}
