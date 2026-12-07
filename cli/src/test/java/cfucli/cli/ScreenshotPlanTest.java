package cfucli.cli;

import module java.base;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScreenshotPlanTest {

    @Test
    void theHostSystemComesFromTheProbe() {
        assertEquals(ScreenshotPlan.Os.MAC, ScreenshotPlan.os(0, "Darwin\n"));
        assertEquals(ScreenshotPlan.Os.LINUX, ScreenshotPlan.os(0, "Linux\n"));
        assertEquals(ScreenshotPlan.Os.WINDOWS, ScreenshotPlan.os(1, ""));
        assertEquals(ScreenshotPlan.Os.WINDOWS, ScreenshotPlan.os(0, "MINGW64_NT-10.0-26100\n"), "Git for Windows has a uname too");
    }

    @Test
    void eachSystemGetsItsOwnCommandThatPrintsThePath() {
        assertTrue(ScreenshotPlan.capture(ScreenshotPlan.Os.MAC, "t").startsWith("screencapture -x /tmp/cfucli-shot-t.png"));
        assertTrue(ScreenshotPlan.capture(ScreenshotPlan.Os.MAC, "t").endsWith("echo /tmp/cfucli-shot-t.png"));
        var win = ScreenshotPlan.capture(ScreenshotPlan.Os.WINDOWS, "t");
        assertTrue(win.contains("-EncodedCommand"));
        var script = new String(Base64.getDecoder().decode(win.substring(win.lastIndexOf(' ') + 1)), StandardCharsets.UTF_16LE);
        assertTrue(script.contains("CopyFromScreen") && script.contains("cfucli-shot-t.png"));
    }

    @Test
    void aFlatPictureIsNotAScreenshot() throws Exception {
        var dir = Files.createTempDirectory("shot");
        var flat = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(flat, "png", dir.resolve("flat.png").toFile());
        var busy = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
        for (var i = 20; i < 26; i++) for (var j = 20; j < 26; j++) busy.setRGB(i, j, 0xFFFFFF);
        ImageIO.write(busy, "png", dir.resolve("busy.png").toFile());
        assertTrue(ScreenshotPlan.oneColour(dir.resolve("flat.png")));
        assertFalse(ScreenshotPlan.oneColour(dir.resolve("busy.png")));
    }
}
