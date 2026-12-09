package cfucli.video;

import module java.base;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Draws the words a tutorial needs onto layers: a title card over the whole frame for its first seconds, and a
 *  caption bar along the bottom. Java2D draws into an image of our own; nothing is shown on any screen. */
final class Words {

    static final Color PANEL = new Color(16, 18, 28, 215), ACCENT = new Color(0xFF, 0x7A, 0x45), TEXT = Color.WHITE, DIM = new Color(0xC8, 0xCC, 0xD8);

    /** The first line large, the rest smaller, centred on a dark panel that covers the frame. */
    static Layer title(String text, int width, int height, long untilNanos) {
        var lines = text.strip().split("\\R");
        var img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var g = graphics(img);
        try {
            g.setColor(PANEL);
            g.fillRect(0, 0, width, height);
            var big = new Font(Font.SANS_SERIF, Font.BOLD, Math.max(22, height / 14));
            var small = new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(16, height / 30));
            var total = g.getFontMetrics(big).getHeight() + (lines.length - 1) * g.getFontMetrics(small).getHeight() * 1.25;
            var y = (int) ((height - total) / 2);
            g.setColor(ACCENT);
            g.fillRect(width / 2 - width / 12, y - height / 30, width / 6, Math.max(4, height / 180));
            for (var i = 0; i < lines.length; i++) {
                var font = i == 0 ? big : small;
                var fm = g.getFontMetrics(font);
                g.setFont(font);
                g.setColor(i == 0 ? TEXT : DIM);
                var line = fit(lines[i], fm, width * 9 / 10);
                g.drawString(line, (width - fm.stringWidth(line)) / 2, y + fm.getAscent());
                y += (int) (i == 0 ? fm.getHeight() * 1.15 : fm.getHeight() * 1.25);
            }
        } finally {
            g.dispose();
        }
        return new Layer(0, 0, width, height, pixels(img), untilNanos);
    }

    /** One or two lines in a bar along the bottom, for as long as the caption is set. */
    static Layer caption(String text, int width, int height) {
        var size = Math.max(16, height / 34);
        var font = new Font(Font.SANS_SERIF, Font.BOLD, size);
        var probe = graphics(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
        var fm = probe.getFontMetrics(font);
        probe.dispose();
        var lines = text.strip().split("\\R");
        var bar = (int) (fm.getHeight() * (lines.length + 0.8));
        var img = new BufferedImage(width, bar, BufferedImage.TYPE_INT_ARGB);
        var g = graphics(img);
        try {
            g.setColor(PANEL);
            g.fillRect(0, 0, width, bar);
            g.setColor(ACCENT);
            g.fillRect(0, 0, Math.max(6, width / 160), bar);
            g.setFont(font);
            g.setColor(TEXT);
            var y = (int) (fm.getHeight() * 0.4);
            for (var line : lines) {
                var fitted = fit(line, fm, width * 19 / 20);
                g.drawString(fitted, (width - fm.stringWidth(fitted)) / 2, y + fm.getAscent());
                y += fm.getHeight();
            }
        } finally {
            g.dispose();
        }
        return new Layer(0, height - bar, width, bar, pixels(img), Long.MAX_VALUE);
    }

    static String fit(String line, java.awt.FontMetrics fm, int max) {
        if (fm.stringWidth(line) <= max) return line;
        var s = line;
        while (s.length() > 1 && fm.stringWidth(s + "...") > max) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    static Graphics2D graphics(BufferedImage img) {
        var g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    static int[] pixels(BufferedImage img) {
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    private Words() {}
}
