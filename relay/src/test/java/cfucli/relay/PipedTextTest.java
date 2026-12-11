package cfucli.relay;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** What the shells put on a pipe for {@code --passphrase-stdin}: the same text however it is encoded. */
class PipedTextTest {

    static final String WORD = "tb-pass-üï-9";

    static String read(byte[] b) throws IOException {
        return PipedText.line(new ByteArrayInputStream(b));
    }

    static byte[] cat(byte[]... parts) {
        var o = new ByteArrayOutputStream();
        for (var p : parts) o.writeBytes(p);
        return o.toByteArray();
    }

    @Test
    void plainAsciiWithLfOrCrLfOrNoLineEnd() throws IOException {
        assertEquals("abc def", read("abc def\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals("abc def", read("abc def\r\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals("abc def", read("abc def".getBytes(StandardCharsets.UTF_8)));
        assertEquals("", read("\r\n".getBytes(StandardCharsets.UTF_8)));
        assertNull(read(new byte[0]));
    }

    @Test
    void utf8WithAndWithoutByteOrderMark() throws IOException {
        var text = (WORD + "\r\n").getBytes(StandardCharsets.UTF_8);
        assertEquals(WORD, read(text));
        assertEquals(WORD, read(cat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, text)));
    }

    @Test
    void utf16WithAndWithoutMark() throws IOException {
        var le = (WORD + "\r\n").getBytes(StandardCharsets.UTF_16LE);
        assertEquals(WORD, read(cat(new byte[] {(byte) 0xFF, (byte) 0xFE}, le)));
        assertEquals(WORD, read(le));
        var be = (WORD + "\r\n").getBytes(StandardCharsets.UTF_16BE);
        assertEquals(WORD, read(cat(new byte[] {(byte) 0xFE, (byte) 0xFF}, be)));
        assertEquals(WORD, read(be));
    }

    @Test
    void aLineThatIsNotUtf8IsReadInTheConsoleCodePage() throws IOException {
        var cp = PipedText.console();
        var bytes = (WORD + "\r\n").getBytes(cp);
        // only meaningful where the code page can write both letters and the result is not valid UTF-8
        if (cp.newEncoder().canEncode(WORD) && !Arrays.equals(bytes, (WORD + "\r\n").getBytes(StandardCharsets.UTF_8))) {
            assertEquals(WORD, read(bytes));
        }
    }

    @Test
    void onlyOneLineIsTakenSoTheNextCanBeRead() throws IOException {
        var in = new ByteArrayInputStream("first\r\nsecond\r\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("first", PipedText.line(in));
        assertEquals("second", PipedText.line(in));
        assertNull(PipedText.line(in));
        var wide = new ByteArrayInputStream("one\r\ntwo\r\n".getBytes(StandardCharsets.UTF_16LE));
        assertEquals("one", PipedText.line(wide));
        assertEquals("two", PipedText.line(wide));
    }
}
