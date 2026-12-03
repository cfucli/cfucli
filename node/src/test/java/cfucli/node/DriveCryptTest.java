package cfucli.node;

import module java.base;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DriveCryptTest {

    @TempDir Path dir;

    byte[] seal(byte[] plain, byte[] key) throws IOException {
        var f = dir.resolve("p" + plain.length);
        Files.write(f, plain);
        try (var in = DriveCrypt.sealing(f, key)) {
            var sealed = in.readAllBytes();
            assertEquals(DriveCrypt.sealedLength(plain.length), sealed.length);
            return sealed;
        }
    }

    byte[] open(byte[] sealed, byte[] key, long size) throws IOException {
        var out = new ByteArrayOutputStream();
        DriveCrypt.open(new ByteArrayInputStream(sealed), out, key, size);
        return out.toByteArray();
    }

    @Test
    void roundTripsAtChunkEdges() throws IOException {
        var key = DriveCrypt.newKey();
        for (var n : new int[]{0, 1, DriveCrypt.CHUNK - 1, DriveCrypt.CHUNK, DriveCrypt.CHUNK + 1, 3 * DriveCrypt.CHUNK + 7}) {
            var plain = new byte[n];
            new Random(n).nextBytes(plain);
            assertArrayEquals(plain, open(seal(plain, key), key, n), "size " + n);
        }
    }

    @Test
    void refusesTamperingTruncationAndTheWrongKey() throws IOException {
        var key = DriveCrypt.newKey();
        var plain = new byte[2 * DriveCrypt.CHUNK + 10];
        new Random(1).nextBytes(plain);
        var sealed = seal(plain, key);
        var flipped = sealed.clone();
        flipped[DriveCrypt.HEADER + 5] ^= 1;
        assertThrows(IOException.class, () -> open(flipped, key, plain.length));
        var cut = Arrays.copyOf(sealed, DriveCrypt.HEADER + 2 * (DriveCrypt.CHUNK + DriveCrypt.TAG));
        assertThrows(IOException.class, () -> open(cut, key, 2L * DriveCrypt.CHUNK));
        assertThrows(IOException.class, () -> open(sealed, DriveCrypt.newKey(), plain.length));
        assertThrows(IOException.class, () -> open(Arrays.copyOf(sealed, sealed.length + 1), key, plain.length));
    }
}
