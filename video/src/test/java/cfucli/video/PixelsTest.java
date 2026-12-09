package cfucli.video;

import module java.base;
import java.awt.Font;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PixelsTest {

    @Test
    void nv12HasLumaThenInterleavedChroma() {
        var shot = Shot.blank(4, 2);
        Arrays.fill(shot.pixels(), 0xFFFFFFFF);
        shot.pixels()[0] = shot.pixels()[1] = shot.pixels()[4] = shot.pixels()[5] = 0xFFFF0000;
        var out = new byte[Nv12.size(4, 2)];
        Nv12.convert(shot, out);
        assertEquals(12, out.length);
        assertEquals(235, out[2] & 255, "white is 235 in limited range");
        assertEquals(63, out[0] & 255, "red's luma in BT.709");
        assertEquals(128, out[10] & 255, "white has no chroma");
        assertEquals(128, out[11] & 255);
        assertTrue((out[9] & 255) > 200, "red pulls Cr up");
        assertTrue((out[8] & 255) < 128, "and Cb down");
    }

    @Test
    void halvingAveragesFourPixels() {
        var big = Shot.blank(4, 4);
        Arrays.fill(big.pixels(), 0xFF000000);
        big.pixels()[0] = 0xFFFFFFFF;
        var small = Shot.blank(2, 2);
        Pixels.half(big, small);
        assertEquals(0xFF3F3F3F, small.pixels()[0]);
        assertEquals(0xFF000000, small.pixels()[3]);
    }

    @Test
    void thePointerIsDrawnAndClippedAtTheEdge() {
        var shot = Shot.blank(20, 20);
        Pixels.pointer(shot, 15, 15, 1);
        assertEquals(0xFF000000, shot.pixels()[15 * 20 + 15], "the tip is outline");
        assertEquals(0xFFFFFFFF, shot.pixels()[17 * 20 + 16], "inside is white");
    }

    @Test
    void anOddScreenLosesItsLastColumn() {
        assertEquals(1366, Shot.even(1366));
        assertEquals(1366, Shot.even(1367));
        assertThrows(IllegalArgumentException.class, () -> new Shot(3, 2, new int[6]));
    }

    @Test
    void paceRepeatsFramesWhenCaptureFallsBehind() {
        var p = new Pace(8);
        assertEquals(1, p.copies(0));
        assertEquals(1, p.copies(125_000_000L));
        assertEquals(0, p.copies(130_000_000L), "too soon: dropped");
        assertEquals(3, p.copies(500_000_000L), "half a second in: frames 3, 4 and 5");
    }

    @Test
    void layersBlendByTheirAlpha() {
        var shot = Shot.blank(2, 2);
        Arrays.fill(shot.pixels(), 0xFF000000);
        new Layer(0, 0, 2, 1, new int[]{0x80FFFFFF, 0x00FFFFFF}, Long.MAX_VALUE).blend(shot, 0);
        assertEquals(0xFF808080, shot.pixels()[0]);
        assertEquals(0xFF000000, shot.pixels()[1], "transparent leaves it alone");
        new Layer(0, 1, 1, 1, new int[]{0xFFFFFFFF}, 10).blend(shot, 11);
        assertEquals(0xFF000000, shot.pixels()[2], "an expired title is not drawn");
    }

    @Test
    void wordsMakeATitleCardAndACaptionBar() {
        var card = Words.title("Scenario 3: a refused knock\ntest-a asks, test-b says no", 640, 360, 5);
        assertEquals(640 * 360, card.argb().length);
        assertTrue(Arrays.stream(card.argb()).anyMatch(p -> (p & 0xFFFFFF) == 0xFFFFFF), "white text drawn");
        var bar = Words.caption("test-b presses Esc", 640, 360);
        assertEquals(360 - bar.height(), bar.y(), "sits on the bottom edge");
        assertTrue(bar.height() > 16 && bar.height() < 120, "one line high: " + bar.height());
    }

    @Test
    void aLongTitleWrapsRatherThanBeingCut() {
        var fm = Words.graphics(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)).getFontMetrics(new Font(Font.SANS_SERIF, Font.BOLD, 40));
        var lines = Words.wrap("Scenario 3 of 11: double-click on Home; test-b's window asks; F2 lets test-a in once", fm, 600, 3);
        assertTrue(lines.size() >= 2 && lines.size() <= 3, lines.toString());
        assertTrue(lines.stream().allMatch(l -> fm.stringWidth(l) <= 600 && !l.endsWith("...")), lines.toString());
        var cut = Words.wrap("word ".repeat(200), fm, 300, 2);
        assertEquals(2, cut.size());
        assertTrue(cut.get(1).endsWith("..."));
    }

    @Test
    void filesAreNamedByUtcTimeAndSide() throws Exception {
        var dir = Files.createTempDirectory("names");
        var at = Instant.parse("2026-12-09T10:15:00Z");
        var first = VideoFiles.name(dir, at, "viewer", ".mp4");
        assertEquals("cfucli-2026-12-09T10-15-00Z-viewer.mp4", first.getFileName().toString());
        Files.createFile(first);
        assertEquals("cfucli-2026-12-09T10-15-00Z-viewer-2.mp4", VideoFiles.name(dir, at, "viewer", ".mp4").getFileName().toString());
        assertEquals("cfucli-2026-12-09T10-15-00Z-a-b.avi", VideoFiles.name(dir, at, "a/b", ".avi").getFileName().toString());
    }
}
