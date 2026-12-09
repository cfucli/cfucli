package cfucli.video;

import module java.base;
import java.awt.MouseInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;

/** Where cfucli has no system capture of its own (Linux on X11): java.awt.Robot, about 20-60 ms a frame, the pointer drawn on. */
final class RobotScreen implements Screen {

    final Robot robot;
    final Rectangle area;
    final int width, height;

    RobotScreen() {
        try {
            robot = new Robot();
            var size = Toolkit.getDefaultToolkit().getScreenSize();
            width = Shot.even(size.width);
            height = Shot.even(size.height);
            area = new Rectangle(0, 0, width, height);
        } catch (Exception e) {
            throw new IllegalStateException("no screen to record here: " + e.getMessage(), e);
        }
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public String kind() { return "awt-robot"; }

    @Override
    public void grab(Shot into) {
        var img = robot.createScreenCapture(area);
        img.getRGB(0, 0, width, height, into.pixels(), 0, width);
        var at = MouseInfo.getPointerInfo();
        if (at != null) Pixels.pointer(into, at.getLocation().x, at.getLocation().y, 1);
    }

    @Override
    public void close() {}
}
