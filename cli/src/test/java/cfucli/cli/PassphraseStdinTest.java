package cfucli.cli;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A passphrase piped by Windows PowerShell 5.1 can arrive behind a byte-order mark; the mark is not part of it. */
class PassphraseStdinTest {

    @Test
    void aByteOrderMarkBeforeThePipedPassphraseIsDropped() {
        var before = System.in;
        try {
            System.setIn(new ByteArrayInputStream("\uFEFFcorrect horse\r\n".getBytes(StandardCharsets.UTF_8)));
            Passphrase.in = null;
            assertArrayEquals("correct horse".toCharArray(), Passphrase.ask("Passphrase: ", true));
        } finally {
            Passphrase.in = null;
            System.setIn(before);
        }
    }
}
