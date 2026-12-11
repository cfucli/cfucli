package cfucli.cli;

import module java.base;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The passphrase of --passphrase-stdin, as the shells deliver it (Windows PowerShell 5.1 can put a byte-order mark
 *  before it, or send UTF-16), and one line serving every question of one command. */
class PassphraseStdinTest {

    static char[] asked(byte[] piped) {
        var before = System.in;
        try {
            System.setIn(new ByteArrayInputStream(piped));
            Passphrase.held = null;
            return Passphrase.ask("Passphrase: ", true);
        } finally {
            Passphrase.held = null;
            System.setIn(before);
        }
    }

    @Test
    void aByteOrderMarkBeforeThePipedPassphraseIsDropped() {
        assertArrayEquals("correct horse".toCharArray(), asked("﻿correct horse\r\n".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void utf16FromPowerShellIsRead() {
        var piped = new ByteArrayOutputStream();
        piped.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xFE});
        piped.writeBytes("café horse\r\n".getBytes(StandardCharsets.UTF_16LE));
        assertArrayEquals("café horse".toCharArray(), asked(piped.toByteArray()));
    }

    @Test
    void theSameLineAnswersASecondQuestionOfOneCommand() {
        var before = System.in;
        try {
            System.setIn(new ByteArrayInputStream("one line only\r\n".getBytes(StandardCharsets.UTF_8)));
            Passphrase.held = null;
            assertArrayEquals("one line only".toCharArray(), Passphrase.ask("first: ", true));
            assertArrayEquals("one line only".toCharArray(), Passphrase.ask("second: ", true));
        } finally {
            Passphrase.held = null;
            System.setIn(before);
        }
    }

    @Test
    void nothingPipedAtAllIsNoPassphrase() {
        assertNull(asked(new byte[0]));
    }
}
