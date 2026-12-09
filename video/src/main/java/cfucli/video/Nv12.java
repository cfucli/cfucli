package cfucli.video;

/** BGRA to NV12 (BT.709, limited range): the luma plane, then one row of interleaved Cb Cr per two rows of pixels,
 *  each the mean of a 2x2 block. What the H.264 encoders of Windows take without a converter in front. */
final class Nv12 {

    static int size(int width, int height) {
        return width * height * 3 / 2;
    }

    static void convert(Shot shot, byte[] out) {
        var w = shot.width();
        var h = shot.height();
        var px = shot.pixels();
        for (var i = 0; i < w * h; i++) {
            var p = px[i];
            out[i] = (byte) luma((p >> 16) & 255, (p >> 8) & 255, p & 255);
        }
        var uv = w * h;
        for (var y = 0; y < h; y += 2) {
            var r0 = y * w;
            var r1 = r0 + w;
            for (var x = 0; x < w; x += 2) {
                var a = px[r0 + x];
                var b = px[r0 + x + 1];
                var c = px[r1 + x];
                var d = px[r1 + x + 1];
                var r = (((a >> 16) & 255) + ((b >> 16) & 255) + ((c >> 16) & 255) + ((d >> 16) & 255) + 2) >> 2;
                var g = (((a >> 8) & 255) + ((b >> 8) & 255) + ((c >> 8) & 255) + ((d >> 8) & 255) + 2) >> 2;
                var bl = ((a & 255) + (b & 255) + (c & 255) + (d & 255) + 2) >> 2;
                out[uv++] = (byte) clamp(((-26 * r - 86 * g + 112 * bl + 128) >> 8) + 128);
                out[uv++] = (byte) clamp(((112 * r - 102 * g - 10 * bl + 128) >> 8) + 128);
            }
        }
    }

    static int luma(int r, int g, int b) {
        return clamp(((47 * r + 157 * g + 16 * b + 128) >> 8) + 16);
    }

    static int clamp(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }

    private Nv12() {}
}
