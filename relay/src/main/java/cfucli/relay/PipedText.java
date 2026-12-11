package cfucli.relay;

import module java.base;

/** One line of text piped to stdin, read the way people's shells actually deliver it (the passphrase of
 *  {@code --passphrase-stdin}). Windows PowerShell 5.1 pipes in whatever {@code $OutputEncoding} says: US-ASCII by
 *  default (a non-ASCII letter arrives as {@code ?}, which no reader can undo), UTF-8 with or without a byte-order mark,
 *  or UTF-16 when set so; cmd pipes the console's code page. A byte-order mark is dropped, UTF-16 is recognised (by its
 *  mark, or by the zero byte next to an ASCII letter), a line that is not valid UTF-8 is read in the console's code
 *  page, and the line end (LF or CR LF) is not part of the text. Bytes are taken only up to the end of the line, so
 *  the next line can be read by the next call. */
public final class PipedText {

    /** The next line, or null when stdin has ended before any byte of one. */
    public static String line(InputStream in) throws IOException {
        var first = in.read();
        if (first < 0) return null;
        var second = in.read();
        var bytes = new ByteArrayOutputStream();
        Charset utf16 = null;
        if (first == 0xFF && second == 0xFE) utf16 = StandardCharsets.UTF_16LE;
        else if (first == 0xFE && second == 0xFF) utf16 = StandardCharsets.UTF_16BE;
        else if (second == 0 && first > 0) utf16 = StandardCharsets.UTF_16LE;
        else if (first == 0 && second > 0) utf16 = StandardCharsets.UTF_16BE;
        if (utf16 != null) {
            var markFirst = first == 0xFF || first == 0xFE;
            if (!markFirst) {
                bytes.write(first);
                bytes.write(second);
            }
            var le = utf16 == StandardCharsets.UTF_16LE;
            while (true) {
                var a = in.read();
                if (a < 0) break;
                var b = in.read();
                if (b < 0) break;
                var unit = le ? a | b << 8 : a << 8 | b;
                if (unit == '\n') break;
                bytes.write(a);
                bytes.write(b);
            }
            return clean(new String(bytes.toByteArray(), utf16));
        }
        // the two bytes already taken, then on to the end of the line and no further
        for (var b : new int[] {first, second}) {
            if (b < 0 || b == '\n') return clean(decode(bytes.toByteArray()));
            bytes.write(b);
        }
        for (var b = in.read(); b >= 0 && b != '\n'; b = in.read()) bytes.write(b);
        return clean(decode(bytes.toByteArray()));
    }

    static String decode(byte[] raw) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException notUtf8) {
            return new String(raw, console());
        }
    }

    /** The code page a console pipe uses (cmd, PowerShell with an OEM {@code $OutputEncoding}); the system one failing that. */
    static Charset console() {
        for (var key : List.of("stdin.encoding", "native.encoding")) {
            var name = System.getProperty(key);
            if (name == null) continue;
            try {
                return Charset.forName(name);
            } catch (RuntimeException unknown) {
                // try the next
            }
        }
        return Charset.defaultCharset();
    }

    private static String clean(String s) {
        if (s.startsWith("﻿")) s = s.substring(1);
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    private PipedText() {}
}
