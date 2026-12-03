package cfucli.node;

import module java.base;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** A file as it sits on Drive: "CFD1", the chunk size, then each 1 MiB chunk sealed with
 *  AES-256-GCM under a key made for this one file. The nonce is the chunk's number, and the last
 *  chunk carries a flag in its additional data, so chunks cannot be reordered, dropped or cut off
 *  at the end without the receiver noticing. Streams both ways; nothing holds the whole file. */
final class DriveCrypt {

    static final byte[] MAGIC = "CFD1".getBytes(StandardCharsets.US_ASCII);
    static final int CHUNK = 1 << 20, TAG = 16, HEADER = 8;

    static byte[] newKey() {
        var k = new byte[32];
        new SecureRandom().nextBytes(k);
        return k;
    }

    static long chunks(long size) {
        return Math.max(1, (size + CHUNK - 1) / CHUNK);
    }

    static long sealedLength(long size) {
        return HEADER + size + chunks(size) * TAG;
    }

    static InputStream sealing(Path file, byte[] key) throws IOException {
        var size = Files.size(file);
        var in = new BufferedInputStream(Files.newInputStream(file), 1 << 16);
        var total = chunks(size);
        var header = ByteBuffer.allocate(HEADER).put(MAGIC).putInt(CHUNK).array();
        var parts = new Enumeration<InputStream>() {
            long i = -1;
            public boolean hasMoreElements() { return i < total; }
            public InputStream nextElement() {
                if (i++ < 0) return new ByteArrayInputStream(header);
                try {
                    var plain = in.readNBytes((int) Math.min(CHUNK, size - (i - 1) * CHUNK));
                    var sealed = cipher(Cipher.ENCRYPT_MODE, key, i - 1, i == total).doFinal(plain);
                    if (i == total) in.close();
                    return new ByteArrayInputStream(sealed);
                } catch (IOException | GeneralSecurityException e) {
                    throw new IllegalStateException("cannot encrypt " + file.getFileName() + ": " + e.getMessage(), e);
                }
            }
        };
        return new SequenceInputStream(parts);
    }

    /** Writes the plain file to {@code out}; throws when anything about it is wrong. */
    static void open(InputStream in, OutputStream out, byte[] key, long size) throws IOException {
        var head = in.readNBytes(HEADER);
        var bb = ByteBuffer.wrap(head);
        if (head.length != HEADER || !Arrays.equals(Arrays.copyOf(head, 4), MAGIC) || bb.getInt(4) != CHUNK) {
            throw new IOException("the Drive file is not a cfucli transfer");
        }
        var total = chunks(size);
        for (var i = 0L; i < total; i++) {
            var want = (int) Math.min(CHUNK, size - i * CHUNK) + TAG;
            var sealed = in.readNBytes(want);
            if (sealed.length != want) throw new IOException("the Drive file ends early, at chunk " + i + " of " + total);
            try {
                out.write(cipher(Cipher.DECRYPT_MODE, key, i, i == total - 1).doFinal(sealed));
            } catch (GeneralSecurityException e) {
                throw new IOException("the Drive file failed its integrity check at chunk " + i + " (altered, or the wrong key)");
            }
        }
        if (in.read() != -1) throw new IOException("the Drive file is longer than offered");
    }

    static Cipher cipher(int mode, byte[] key, long index, boolean last) throws GeneralSecurityException {
        var c = Cipher.getInstance("AES/GCM/NoPadding");
        var nonce = ByteBuffer.allocate(12).putInt(0).putLong(index).array();
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG * 8, nonce));
        c.updateAAD(new byte[]{(byte) (last ? 1 : 0)});
        return c;
    }

    private DriveCrypt() {}
}
