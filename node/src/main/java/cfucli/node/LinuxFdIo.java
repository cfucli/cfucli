package cfucli.node;

import module java.base;
import leasegate.transport.Links;
import static cfucli.node.LinuxLibc.*;
import static java.lang.foreign.ValueLayout.*;

/** NUL-delimited frames over one accepted Linux socket, as leasegate's FdIo does on macOS.
 *  Stopgap until leasegate PRP 0014 (FdIo cannot load on Linux today). */
final class LinuxFdIo implements Links.Duplex {

    static final int BUF = 65536;

    final Arena arena = Arena.ofAuto();
    final int fd;
    final MemorySegment readBuf = arena.allocate(BUF);
    final MemorySegment readCap = capture(arena), writeCap = capture(arena);
    MemorySegment writeBuf = arena.allocate(BUF);
    byte[] carry = new byte[0];
    int carryPos;
    final AtomicBoolean closed = new AtomicBoolean();

    LinuxFdIo(int fd) {
        this.fd = fd;
    }

    @Override public void writeFrame(String json) {
        var bytes = (json + "\0").getBytes(StandardCharsets.UTF_8);
        write(bytes, 0, bytes.length);
    }

    @Override public synchronized void write(byte[] bytes, int start, int len) {
        if (len > writeBuf.byteSize()) writeBuf = arena.allocate(len);
        MemorySegment.copy(bytes, start, writeBuf, JAVA_BYTE, 0, len);
        long off = 0;
        try {
            while (off < len) {
                var n = (long) send.invoke(writeCap, fd, writeBuf.asSlice(off), (long) len - off, MSG_NOSIGNAL);
                if (n < 0) {
                    if (errno(writeCap) == EINTR) continue;
                    throw fail("send", writeCap);
                }
                off += n;
            }
        } catch (Throwable t) {
            throw unchecked(t);
        }
    }

    /** Bytes into the read buffer; 0 at end of stream or after close. */
    long fill() {
        try {
            while (true) {
                if (closed.get()) return 0;
                var got = (long) recv.invoke(readCap, fd, readBuf, (long) BUF, 0);
                if (got >= 0) return got;
                if (errno(readCap) == EINTR) continue;
                if (closed.get()) return 0;
                throw fail("recv", readCap);
            }
        } catch (Throwable t) {
            throw unchecked(t);
        }
    }

    @Override public int read(byte[] buf, int off, int len) {
        if (carryPos >= carry.length) {
            var got = fill();
            if (got == 0) return -1;
            carry = readBuf.asSlice(0, got).toArray(JAVA_BYTE);
            carryPos = 0;
        }
        var n = Math.min(len, carry.length - carryPos);
        System.arraycopy(carry, carryPos, buf, off, n);
        carryPos += n;
        return n;
    }

    @Override public String readFrame() {
        var acc = new ByteArrayOutputStream();
        while (true) {
            while (carryPos < carry.length) {
                var b = carry[carryPos++];
                if (b == 0) return acc.toString(StandardCharsets.UTF_8);
                acc.write(b);
            }
            var got = fill();
            if (got == 0) return null;
            carry = readBuf.asSlice(0, got).toArray(JAVA_BYTE);
            carryPos = 0;
        }
    }

    @Override public void cancelPendingIo() {
        if (closed.get()) return;
        try {
            shutdown.invoke(capture(arena), fd, SHUT_RDWR);
        } catch (Throwable ignored) {
        }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try (var a = Arena.ofConfined()) {
            var cap = capture(a);
            shutdown.invoke(cap, fd, SHUT_RDWR);
            LinuxLibc.close.invoke(cap, fd);
        } catch (Throwable ignored) {
        }
    }
}
