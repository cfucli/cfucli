package cfucli.app;

import module java.base;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.paint.Color;
import littlejlib.fxtray.Png;

/** {@link IconSheet} written to a PNG instead of shown in a window, so the icons can be looked at
 *  from a file - every role in a row, every size at 1:1 and again at 4x. The background is the
 *  mid grey a taskbar tends to be, which is where contrast problems show.
 *  <p>
 *  mvn exec:java -Dexec.mainClass=cfucli.app.IconPng -Dexec.classpathScope=test -Dexec.args=out.png */
public final class IconPng {

    public static void main(String[] args) throws Exception {
        var out = Paths.get(args.length > 0 ? args[0] : "icons.png");
        var ready = new CountDownLatch(1);
        Platform.startup(ready::countDown);
        ready.await();
        var done = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        Platform.runLater(() -> {
            try {
                write(out);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) throw new IllegalStateException(failure.get());
        System.out.println("wrote " + out.toAbsolutePath());
    }

    static void write(Path out) throws IOException {
        var roles = List.of(Icons.HOST_ACCENT, Icons.VIEWER_ACCENT, Icons.TRAY_ACCENT);
        int[] sizes = {16, 24, 32, 48, 64, 128};
        var width = 12;
        for (var s : sizes) width += s * 4 + 14;
        var rowH = 12 + 128 + 10 + 128 * 4 + 12;
        var sheet = new Canvas(width, rowH * roles.size());
        var g = sheet.getGraphicsContext2D();
        g.setFill(Color.web("#7A7F94"));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (var r = 0; r < roles.size(); r++) {
            var x = 12;
            var y = 12 + r * rowH;
            for (var s : sizes) {
                var img = Icons.render(s, roles.get(r));
                g.drawImage(img, x, y);
                g.drawImage(img, x, y + 138, s * 4, s * 4);
                x += s * 4 + 14;
            }
        }
        var shot = sheet.snapshot(null, null);
        var w = (int) shot.getWidth();
        var h = (int) shot.getHeight();
        Files.write(out, Png.encode(pixels(shot, w, h), w, h));
    }

    static int[] pixels(Image image, int w, int h) {
        var px = new int[w * h];
        image.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), px, 0, w);
        return px;
    }

    private IconPng() {}
}
