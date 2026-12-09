package cfucli.video;

import module java.base;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;

/** The fallback that always works: each frame a JPEG, in an AVI 1.0 file with an index. Plays in VLC, mpv, Windows'
 *  own players and every editor; browsers will not play it, which is why it is only the fallback. Pure Java. */
final class MjpegAvi implements Encoder {

    static final int HEADER = 224, LIMIT = 1_900_000_000;

    final Path file;
    final FileChannel out;
    final int width, height, fps;
    final Pace pace;
    final ByteArrayOutputStream jpeg = new ByteArrayOutputStream(1 << 18);
    ByteBuffer entries = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);
    long position = HEADER;
    int frames, biggest;

    MjpegAvi(Path file, int width, int height, int fps) {
        this.file = file;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.pace = new Pace(fps);
        try {
            out = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            out.write(header(), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void frame(Shot shot, long nanos) {
        var copies = pace.copies(nanos);
        if (position > LIMIT) return;
        try {
            jpeg.reset();
            encode(shot);
            var bytes = jpeg.toByteArray();
            for (var c = 0; c < copies; c++) chunk(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void encode(Shot shot) throws IOException {
        var model = new DirectColorModel(24, 0xFF0000, 0xFF00, 0xFF);
        var raster = Raster.createPackedRaster(new DataBufferInt(shot.pixels(), shot.width() * shot.height()), shot.width(), shot.height(),
                shot.width(), model.getMasks(), null);
        var image = new BufferedImage(model, raster, false, null);
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var ios = ImageIO.createImageOutputStream(jpeg)) {
            writer.setOutput(ios);
            var param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.8f);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    void chunk(byte[] data) throws IOException {
        var padded = data.length + (data.length & 1);
        var head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(fourcc("00dc")).putInt(data.length).flip();
        out.write(head, position);
        out.write(ByteBuffer.wrap(data), position + 8);
        if (padded != data.length) out.write(ByteBuffer.wrap(new byte[1]), position + 8 + data.length);
        if (entries.remaining() < 16) entries = ByteBuffer.allocate(entries.capacity() * 2).order(ByteOrder.LITTLE_ENDIAN).put(entries.flip());
        entries.put(fourcc("00dc")).putInt(0x10).putInt((int) (position - (HEADER - 4))).putInt(data.length);
        position += 8 + padded;
        frames++;
        biggest = Math.max(biggest, data.length);
    }

    /** RIFF AVI, hdrl with avih and one video stream (strh, strf), then the start of movi: 224 bytes, sizes patched at close. */
    ByteBuffer header() {
        var b = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
        b.put(fourcc("RIFF")).putInt(0).put(fourcc("AVI "));
        b.put(fourcc("LIST")).putInt(192).put(fourcc("hdrl"));
        b.put(fourcc("avih")).putInt(56).putInt(1_000_000 / fps).putInt(0).putInt(0).putInt(0x10).putInt(0).putInt(0).putInt(1)
                .putInt(0).putInt(width).putInt(height).putInt(0).putInt(0).putInt(0).putInt(0);
        b.put(fourcc("LIST")).putInt(116).put(fourcc("strl"));
        b.put(fourcc("strh")).putInt(56).put(fourcc("vids")).put(fourcc("MJPG")).putInt(0).putShort((short) 0).putShort((short) 0)
                .putInt(0).putInt(1).putInt(fps).putInt(0).putInt(0).putInt(0).putInt(-1).putInt(0)
                .putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);
        b.put(fourcc("strf")).putInt(40).putInt(40).putInt(width).putInt(height).putShort((short) 1).putShort((short) 24)
                .put(fourcc("MJPG")).putInt(width * height * 3).putInt(0).putInt(0).putInt(0).putInt(0);
        b.put(fourcc("LIST")).putInt(0).put(fourcc("movi"));
        return b.flip();
    }

    @Override
    public void close() {
        try {
            var idx = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(fourcc("idx1")).putInt(entries.position()).flip();
            out.write(idx, position);
            out.write(entries.flip(), position + 8);
            var end = position + 8 + entries.limit();
            patch(4, (int) (end - 8));
            patch(HEADER - 8, (int) (position - (HEADER - 4)));
            patch(36, (int) Math.min(Integer.MAX_VALUE, (long) biggest * fps));
            patch(48, frames);
            patch(60, biggest);
            patch(140, frames);
            patch(144, biggest);
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void patch(long at, int value) throws IOException {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).flip(), at);
    }

    static byte[] fourcc(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    @Override public String kind() { return "mjpeg-avi"; }
    @Override public Path file() { return file; }
}
