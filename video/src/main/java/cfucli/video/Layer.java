package cfucli.video;

/** Words laid over the video: a rectangle of ARGB pixels at (x, y), shown until {@code untilNanos} on the recording's
 *  clock (Long.MAX_VALUE for as long as it is set). Built once when the words change, blended into every frame. */
record Layer(int x, int y, int width, int height, int[] argb, long untilNanos) {

    Layer {
        if (argb.length < width * height) throw new IllegalArgumentException("layer pixels do not fill " + width + "x" + height);
    }

    void blend(Shot shot, long nanos) {
        if (nanos > untilNanos) return;
        var dst = shot.pixels();
        var w = shot.width();
        for (var row = 0; row < height; row++) {
            var sy = y + row;
            if (sy < 0 || sy >= shot.height()) continue;
            for (var col = 0; col < width; col++) {
                var sx = x + col;
                if (sx < 0 || sx >= w) continue;
                var s = argb[row * width + col];
                var a = s >>> 24;
                if (a == 0) continue;
                var i = sy * w + sx;
                if (a == 255) {
                    dst[i] = s;
                    continue;
                }
                var d = dst[i];
                var r = (((s >> 16) & 255) * a + ((d >> 16) & 255) * (255 - a)) / 255;
                var g = (((s >> 8) & 255) * a + ((d >> 8) & 255) * (255 - a)) / 255;
                var b = ((s & 255) * a + (d & 255) * (255 - a)) / 255;
                dst[i] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
    }
}
