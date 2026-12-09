package cfucli.video;

/** Small pixel work on shots: halving a screen too large to record whole, and the pointer where the system leaves it out. */
final class Pixels {

    /** Each output pixel the mean of four. {@code to} is half the size of {@code from}. */
    static void half(Shot from, Shot to) {
        var src = from.pixels();
        var dst = to.pixels();
        var w = from.width();
        for (var y = 0; y < to.height(); y++) {
            var r0 = 2 * y * w;
            var r1 = r0 + w;
            var o = y * to.width();
            for (var x = 0; x < to.width(); x++) {
                var a = src[r0 + 2 * x];
                var b = src[r0 + 2 * x + 1];
                var c = src[r1 + 2 * x];
                var d = src[r1 + 2 * x + 1];
                dst[o + x] = 0xFF000000
                        | ((((a >> 16) & 255) + ((b >> 16) & 255) + ((c >> 16) & 255) + ((d >> 16) & 255)) >> 2) << 16
                        | ((((a >> 8) & 255) + ((b >> 8) & 255) + ((c >> 8) & 255) + ((d >> 8) & 255)) >> 2) << 8
                        | (((a & 255) + (b & 255) + (c & 255) + (d & 255)) >> 2);
            }
        }
    }

    /** The classic arrow, 12 wide and 19 high: '#' outline, '.' fill. */
    static final String[] ARROW = {
        "#",
        "##",
        "#.#",
        "#..#",
        "#...#",
        "#....#",
        "#.....#",
        "#......#",
        "#.......#",
        "#........#",
        "#.........#",
        "#..........#",
        "#......#####",
        "#...#..#",
        "#..##..#",
        "#.#  #..#",
        "##   #..#",
        "#     #..#",
        "      ###"};

    /** Draws the arrow with its tip at (x, y), {@code scale} times its size (a Retina screen wants 2). */
    static void pointer(Shot shot, int x, int y, int scale) {
        var p = shot.pixels();
        for (var row = 0; row < ARROW.length; row++)
            for (var col = 0; col < ARROW[row].length(); col++) {
                var ch = ARROW[row].charAt(col);
                if (ch == ' ') continue;
                var colour = ch == '#' ? 0xFF000000 : 0xFFFFFFFF;
                for (var dy = 0; dy < scale; dy++)
                    for (var dx = 0; dx < scale; dx++) {
                        var px = x + col * scale + dx;
                        var py = y + row * scale + dy;
                        if (px >= 0 && py >= 0 && px < shot.width() && py < shot.height()) p[py * shot.width() + px] = colour;
                    }
            }
    }

    private Pixels() {}
}
