package cfucli.node;

import module java.base;

import static java.lang.foreign.ValueLayout.*;

/** {@code GetNamedPipeServerProcessId}: which process serves the pipe a client has just opened, as
 *  the kernel knows it. Not in leasegate-transport 0.3.1 (leasegate PRP 0015). Windows only: the
 *  class is first touched on the Windows path, so kernel32 is never looked up elsewhere. */
final class PipeServerPid {

    static final MethodHandle GET = Linker.nativeLinker().downcallHandle(
            SymbolLookup.libraryLookup("kernel32", Arena.global()).find("GetNamedPipeServerProcessId").orElseThrow(),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));

    static long of(MemorySegment pipe) {
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_INT);
            if ((int) GET.invokeExact(pipe, out) == 0) throw new IllegalStateException("GetNamedPipeServerProcessId failed");
            return Integer.toUnsignedLong(out.get(JAVA_INT, 0));
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private PipeServerPid() {}
}
