package cfucli.cli;

import module java.base;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** What to run on the far machine to take a picture of its desktop, and whether the picture is worth keeping.
 *  The command prints the path of the file it wrote, so the caller needs to know nothing about the far temp folder. */
final class ScreenshotPlan {

    enum Os { WINDOWS, MAC, LINUX }

    static final String PROBE = "uname -s";

    static Os os(int exitCode, String stdout) {
        if (exitCode != 0) return Os.WINDOWS;
        return switch (stdout.strip()) {
            case "Darwin" -> Os.MAC;
            case "Linux" -> Os.LINUX;
            default -> Os.WINDOWS;
        };
    }

    static String capture(Os os, String stamp) {
        var file = "cfucli-shot-" + stamp + ".png";
        return switch (os) {
            case MAC -> "screencapture -x /tmp/" + file + " && echo /tmp/" + file;
            case LINUX -> "(import -window root /tmp/" + file + " || scrot -o /tmp/" + file + ") && echo /tmp/" + file;
            case WINDOWS -> "powershell -NoProfile -NonInteractive -EncodedCommand " + encoded(file);
        };
    }

    static String remove(Os os, String path) {
        return os == Os.WINDOWS ? "powershell -NoProfile -Command Remove-Item -Force '" + path + "'" : "rm -f '" + path + "'";
    }

    static String encoded(String file) {
        var script = "Add-Type -AssemblyName System.Windows.Forms,System.Drawing;"
                + "$b=[System.Windows.Forms.Screen]::PrimaryScreen.Bounds;$i=New-Object System.Drawing.Bitmap $b.Width,$b.Height;"
                + "[System.Drawing.Graphics]::FromImage($i).CopyFromScreen($b.Location,[System.Drawing.Point]::Empty,$b.Size);"
                + "$p=Join-Path ([IO.Path]::GetTempPath()) '" + file + "';$i.Save($p);$p";
        return Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
    }

    /** A capture with no screen-recording permission comes back as one flat colour; that is not a picture of anything. */
    static boolean oneColour(Path png) throws IOException {
        var img = ImageIO.read(png.toFile());
        if (img == null) return true;
        var first = img.getRGB(0, 0);
        for (var y = 0; y < img.getHeight(); y += 4)
            for (var x = 0; x < img.getWidth(); x += 4)
                if (img.getRGB(x, y) != first) return false;
        return true;
    }

    private ScreenshotPlan() {}
}
