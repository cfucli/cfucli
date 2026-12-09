package cfucli.app;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The window's --passphrase-stdin drops a byte-order mark that Windows PowerShell 5.1 can put before what it pipes. */
class StdinPassphraseBomTest {

    @Test
    void theMarkIsNotPartOfThePassphrase() {
        StdinPassphrase.read(new ByteArrayInputStream("\uFEFFcorrect horse\n".getBytes(StandardCharsets.UTF_8)));
        assertArrayEquals("correct horse".toCharArray(), StdinPassphrase.take().orElseThrow());
    }
}
