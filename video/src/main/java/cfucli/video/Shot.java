package cfucli.video;

/** One picture of the screen: pixels as 0xAARRGGBB ints, row after row, top first, which is BGRA in memory on every
 *  machine cfucli runs on. The array is reused from frame to frame; an encoder must be done with it when it returns. */
public record Shot(int width, int height, int[] pixels) {

    public Shot {
        if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0)
            throw new IllegalArgumentException("a video frame needs an even, positive size, not " + width + "x" + height);
        if (pixels.length < width * height) throw new IllegalArgumentException("too few pixels for " + width + "x" + height);
    }

    public static Shot blank(int width, int height) {
        return new Shot(width & ~1, height & ~1, new int[(width & ~1) * (height & ~1)]);
    }

    /** A screen of an odd size loses its last column or row: H.264 and NV12 work in pairs of pixels. */
    public static int even(int n) {
        return Math.max(2, n & ~1);
    }
}
