package cfucli.video;

/** A rectangle of another screen, in that screen's pixels. The pointer is already drawn by the screen underneath. */
final class RegionScreen implements Screen {

    final Screen inner;
    final Shot full;
    final int x, y, width, height;

    RegionScreen(Screen inner, int x, int y, int w, int h) {
        this.inner = inner;
        this.x = Math.max(0, Math.min(x, inner.width() - 2));
        this.y = Math.max(0, Math.min(y, inner.height() - 2));
        this.width = Shot.even(Math.min(w, inner.width() - this.x));
        this.height = Shot.even(Math.min(h, inner.height() - this.y));
        this.full = Shot.blank(inner.width(), inner.height());
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public String kind() { return inner.kind() + " (region)"; }

    @Override
    public void grab(Shot into) {
        inner.grab(full);
        for (var row = 0; row < height; row++)
            System.arraycopy(full.pixels(), (y + row) * full.width() + x, into.pixels(), row * width, width);
    }

    @Override
    public void close() {
        inner.close();
    }
}
