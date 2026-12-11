package cfucli.video;

/** A screen that is only arithmetic: a moving square on a dark ground. No window and no real screen is ever read. */
final class SyntheticScreen implements Screen {

    final int width, height;
    int index;

    SyntheticScreen(int width, int height) {
        this.width = width;
        this.height = height;
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public String kind() { return "synthetic"; }

    @Override
    public void grab(Shot into) {
        Frames.moving(into, index++);
    }

    @Override
    public void close() {}
}
