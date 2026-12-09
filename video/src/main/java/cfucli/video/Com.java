package cfucli.video;

import module java.base;

import static cfucli.video.Ffm.*;

/** Just enough COM to drive Media Foundation: a method is a slot in the object's vtable, called with the object
 *  first. One handle per call shape; an HRESULT below zero is an error and is thrown with the step that failed. */
final class Com {

    static final MethodHandle
        P_I = at(I, P),
        PP_I = at(I, P, P),
        PI_I = at(I, P, I),
        PL_I = at(I, P, L),
        PPP_I = at(I, P, P, P),
        PPI_I = at(I, P, P, I),
        PPL_I = at(I, P, P, L),
        PIP_I = at(I, P, I, P),
        PIPP_I = at(I, P, I, P, P),
        PPPP_I = at(I, P, P, P, P);

    static final int RELEASE = 2;

    /** The function in slot {@code index} of {@code object}'s vtable. */
    static MemorySegment slot(MemorySegment object, int index) {
        var vtable = object.reinterpret(8).get(P, 0).reinterpret((index + 1) * 8L);
        return vtable.getAtIndex(P, index);
    }

    static void check(int hr, String step) {
        if (hr < 0) throw new IllegalStateException(step + " failed: HRESULT 0x" + Integer.toHexString(hr).toUpperCase());
    }

    static void release(MemorySegment object) {
        if (object == null || object.equals(NULL)) return;
        try {
            var ignored = (int) P_I.invokeExact(slot(object, RELEASE), object);
        } catch (Throwable ignored) {
        }
    }

    /** A GUID as Windows lays it out: the first three fields little-endian, the last eight bytes as written. */
    static MemorySegment guid(String text) {
        var hex = text.replace("-", "");
        var g = Arena.global().allocate(16);
        g.set(ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 0, (int) Long.parseLong(hex.substring(0, 8), 16));
        g.set(ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 4, (short) Integer.parseInt(hex.substring(8, 12), 16));
        g.set(ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 6, (short) Integer.parseInt(hex.substring(12, 16), 16));
        for (var i = 0; i < 8; i++) g.set(ValueLayout.JAVA_BYTE, 8 + i, (byte) Integer.parseInt(hex.substring(16 + 2 * i, 18 + 2 * i), 16));
        return g;
    }

    /** A Media Foundation media subtype: a FOURCC in the first field of the common base GUID. */
    static MemorySegment fourcc(String code) {
        var v = code.charAt(0) | code.charAt(1) << 8 | code.charAt(2) << 16 | code.charAt(3) << 24;
        return guid(String.format("%08x-0000-0010-8000-00aa00389b71", v));
    }

    private Com() {}
}
