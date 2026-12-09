package cfucli.video;

import module java.base;

import static java.lang.foreign.ValueLayout.*;

/** The few FFM shapes every native binding here uses: a function by name, a function by address (a COM vtable slot), errors. */
final class Ffm {

    static final Linker LINKER = Linker.nativeLinker();
    static final MemorySegment NULL = MemorySegment.NULL;
    static final AddressLayout P = ADDRESS;
    static final ValueLayout.OfInt I = JAVA_INT;
    static final ValueLayout.OfLong L = JAVA_LONG;

    static SymbolLookup lib(String name) {
        return SymbolLookup.libraryLookup(name, Arena.global());
    }

    static FunctionDescriptor shape(MemoryLayout result, MemoryLayout... args) {
        return result == null ? FunctionDescriptor.ofVoid(args) : FunctionDescriptor.of(result, args);
    }

    static MethodHandle fn(SymbolLookup lib, String name, MemoryLayout result, MemoryLayout... args) {
        return LINKER.downcallHandle(lib.findOrThrow(name), shape(result, args));
    }

    /** A handle whose first argument is the address to call: for vtable slots and other function pointers. */
    static MethodHandle at(MemoryLayout result, MemoryLayout... args) {
        return LINKER.downcallHandle(shape(result, args));
    }

    static RuntimeException fail(Throwable t) {
        if (t instanceof Error e) throw e;
        return t instanceof RuntimeException r ? r : new IllegalStateException(t);
    }

    static MemorySegment wide(Arena a, String s) {
        return a.allocateFrom(s, StandardCharsets.UTF_16LE);
    }

    private Ffm() {}
}
