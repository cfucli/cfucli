package cfucli.video;

import module java.base;

import static cfucli.video.Ffm.*;
import static java.lang.foreign.ValueLayout.*;

/** The Objective-C runtime through FFM, for AVFoundation: classes, selectors, objc_msgSend bound once per call shape,
 *  autorelease pools, and one global block (a completion handler that does nothing). Loaded only on macOS. */
final class Objc {

    static final SymbolLookup
        OBJC = lib("/usr/lib/libobjc.A.dylib"),
        SYSTEM = lib("/usr/lib/libSystem.B.dylib");
    static final StructLayout CMTIME = MemoryLayout.structLayout(JAVA_LONG.withName("value"), JAVA_INT.withName("timescale"),
            JAVA_INT.withName("flags"), JAVA_LONG.withName("epoch"));
    static final ValueLayout.OfByte B = JAVA_BYTE;

    static final MethodHandle
        getClass = fn(OBJC, "objc_getClass", P, P),
        selector = fn(OBJC, "sel_registerName", P, P),
        poolPush = fn(OBJC, "objc_autoreleasePoolPush", P),
        poolPop = fn(OBJC, "objc_autoreleasePoolPop", null, P),
        send = msg(P, P, P),
        sendP = msg(P, P, P, P),
        sendPP = msg(P, P, P, P, P),
        sendPPP = msg(P, P, P, P, P, P),
        sendPPL = msg(P, P, P, P, P, L),
        sendI = msg(P, P, P, I),
        sendLong = msg(L, P, P),
        sendBool = msg(B, P, P),
        sendBoolP = msg(B, P, P, P),
        sendBoolPTime = msg(B, P, P, P, CMTIME),
        voidP = msg(null, P, P, P),
        voidBool = msg(null, P, P, B),
        voidTime = msg(null, P, P, CMTIME),
        voidNone = msg(null, P, P);

    static MethodHandle msg(MemoryLayout result, MemoryLayout... args) {
        return fn(OBJC, "objc_msgSend", result, args);
    }

    static MemorySegment cls(String name) {
        try (var a = Arena.ofConfined()) {
            var c = (MemorySegment) getClass.invokeExact(a.allocateFrom(name));
            if (c.equals(NULL)) throw new IllegalStateException("no Objective-C class " + name);
            return c;
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    static MemorySegment sel(String name) {
        try (var a = Arena.ofConfined()) {
            return (MemorySegment) selector.invokeExact(a.allocateFrom(name));
        } catch (Throwable t) {
            throw fail(t);
        }
    }

    static MemorySegment call(MemorySegment target, String selector) throws Throwable {
        return (MemorySegment) send.invokeExact(target, sel(selector));
    }

    static MemorySegment call(MemorySegment target, String selector, MemorySegment arg) throws Throwable {
        return (MemorySegment) sendP.invokeExact(target, sel(selector), arg);
    }

    /** An autoreleased NSString. */
    static MemorySegment string(String s) throws Throwable {
        try (var a = Arena.ofConfined()) {
            return call(cls("NSString"), "stringWithUTF8String:", a.allocateFrom(s));
        }
    }

    static String text(MemorySegment nsString) throws Throwable {
        if (nsString.equals(NULL)) return null;
        var utf8 = call(nsString, "UTF8String");
        return utf8.equals(NULL) ? null : utf8.reinterpret(Long.MAX_VALUE).getString(0);
    }

    /** An NSString constant a framework exports, such as AVFileTypeMPEG4: the symbol holds the pointer. */
    static MemorySegment constant(SymbolLookup framework, String name) {
        return framework.findOrThrow(name).reinterpret(8).get(P, 0);
    }

    static MemorySegment number(int n) throws Throwable {
        return (MemorySegment) sendI.invokeExact(cls("NSNumber"), sel("numberWithInt:"), n);
    }

    static MemorySegment time(Arena arena, long micros) {
        var t = arena.allocate(CMTIME);
        t.set(JAVA_LONG, 0, micros);
        t.set(JAVA_INT, 8, 1_000_000);
        t.set(JAVA_INT, 12, 1);
        return t;
    }

    static void doneNothing(MemorySegment block) {}

    /** A global block whose body does nothing: enough to call an API that insists on a completion handler. */
    static final MemorySegment NOOP_BLOCK = noopBlock();

    static MemorySegment noopBlock() {
        try {
            var stub = LINKER.upcallStub(MethodHandles.lookup().findStatic(Objc.class, "doneNothing",
                    MethodType.methodType(void.class, MemorySegment.class)), FunctionDescriptor.ofVoid(P), Arena.global());
            var descriptor = Arena.global().allocate(16);
            descriptor.set(JAVA_LONG, 8, 32);
            var block = Arena.global().allocate(32, 8);
            block.set(P, 0, SYSTEM.findOrThrow("_NSConcreteGlobalBlock"));
            block.set(JAVA_INT, 8, 1 << 28);
            block.set(P, 16, stub);
            block.set(P, 24, descriptor);
            return block;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private Objc() {}
}
