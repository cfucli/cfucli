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

    /** The first line large, the rest smaller, centred on a dark panel that covers the frame; long lines wrap. */
    static Layer title(String text, int width, int height, long untilNanos) {
        var img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var g = graphics(img);
        try {
            g.setColor(PANEL);
            g.fillRect(0, 0, width, height);
            var big = g.getFontMetrics(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(22, height / 16)));
            var small = g.getFontMetrics(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(16, height / 32)));
            var given = text.strip().split("\\R");
            var rows = new ArrayList<Map.Entry<String, java.awt.FontMetrics>>();
            for (var i = 0; i < given.length; i++) {
                var fm = i == 0 ? big : small;
                for (var line : wrap(given[i], fm, width * 9 / 10, i == 0 ? 3 : 2)) rows.add(Map.entry(line, fm));
            }
            var total = rows.stream().mapToDouble(r -> r.getValue().getHeight() * 1.2).sum();
            var y = (int) ((height - total) / 2);
            g.setColor(ACCENT);
            g.fillRect(width / 2 - width / 12, y - height / 30, width / 6, Math.max(4, height / 180));
            for (var r : rows) {
                var fm = r.getValue();
                g.setFont(fm.getFont());
                g.setColor(fm == big ? TEXT : DIM);
                g.drawString(r.getKey(), (width - fm.stringWidth(r.getKey())) / 2, y + fm.getAscent());
                y += (int) (fm.getHeight() * 1.2);
            }
        } finally {
            g.dispose();
        }
        return new Layer(0, 0, width, height, pixels(img), untilNanos);
    }

    /** A bar along the bottom, for as long as the caption is set; a long line wraps onto a second. */
    static Layer caption(String text, int width, int height) {
        var font = new Font(Font.SANS_SERIF, Font.BOLD, Math.max(16, height / 34));
        var probe = graphics(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
        var fm = probe.getFontMetrics(font);
        probe.dispose();
        var lines = new ArrayList<String>();
        for (var line : text.strip().split("\\R")) lines.addAll(wrap(line, fm, width * 19 / 20, 2));
        var bar = (int) (fm.getHeight() * (lines.size() + 0.8));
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
                g.drawString(line, (width - fm.stringWidth(line)) / 2, y + fm.getAscent());
                y += fm.getHeight();
            }
        } finally {
            g.dispose();
        }
        return new Layer(0, height - bar, width, bar, pixels(img), Long.MAX_VALUE);
    }

    /** Words onto lines no wider than {@code max}, at most {@code most} of them; what does not fit ends in "...". */
    static List<String> wrap(String text, java.awt.FontMetrics fm, int max, int most) {
        var lines = new ArrayList<String>();
        var line = "";
        for (var word : text.strip().split(" +")) {
            var next = line.isEmpty() ? word : line + " " + word;
            if (fm.stringWidth(next) <= max || line.isEmpty()) line = next;
            else {
                lines.add(line);
                line = word;
            }
        }
        lines.add(line);
        if (lines.size() > most) {
            var kept = new ArrayList<>(lines.subList(0, most));
            kept.set(most - 1, fit(kept.get(most - 1) + " " + String.join(" ", lines.subList(most, lines.size())), fm, max));
            return kept.stream().map(l -> fit(l, fm, max)).toList();
        }
        return lines.stream().map(l -> fit(l, fm, max)).toList();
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
