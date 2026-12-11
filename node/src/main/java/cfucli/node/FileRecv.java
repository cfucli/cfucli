package cfucli.node;

import module java.base;

/** One file arriving in chunks over the relay. Written to a part-file beside its destination so
 *  the last step is a rename on the same volume, and verified against the sender's digest before
 *  that rename happens - a truncated or reordered transfer must not become the file. */
final class FileRecv implements Closeable {

    final String xferId, name, sha, route;
    final long size;
    final int chunks;
    final Path target, temp;
    final long startedAt = System.currentTimeMillis();

    /** Set when the file is a program or script: it is placed only after the person here said yes (Programs). */
    volatile CompletableFuture<Boolean> approval;
    OutputStream out;
    int received;
    long bytes;

    FileRecv(String xferId, String name, Path target, long size, String sha, int chunks, String route) {
        this.xferId = xferId;
        this.name = name;
        this.target = target;
        this.size = size;
        this.sha = sha;
        this.chunks = chunks;
        this.route = route;
        this.temp = FilePaths.tempBeside(target);
    }

    void chunk(byte[] data) {
        try {
            if (out == null) out = new BufferedOutputStream(Files.newOutputStream(temp,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE), 1 << 16);
            out.write(data);
            received++;
            bytes += data.length;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write " + temp, e);
        }
    }

    /** Waits for the person's answer when there is a question; false when it was no (the sender was already told, and the
     *  part-file is removed by the abort). */
    boolean allowed() {
        var a = approval;
        if (a == null) return true;
        try {
            return a.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }

    boolean complete() {
        return received >= chunks;
    }

    Path finish() {
        try {
            if (out != null) out.close();
            out = null;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot close " + temp, e);
        }
        if (bytes != size) {
            throw new IllegalStateException(name + " arrived as " + FileRoute.human(bytes)
                                            + " but was offered as " + FileRoute.human(size));
        }
        if (sha != null && !sha.isBlank() && !sha.equalsIgnoreCase(FilePaths.sha256(temp))) {
            throw new IllegalStateException(name + " failed its checksum - nothing was written to " + target);
        }
        FilePaths.place(temp, target);
        return target;
    }

    long millis() {
        return System.currentTimeMillis() - startedAt;
    }

    @Override
    public void close() {
        try {
            if (out != null) out.close();
        } catch (IOException ignored) {
        }
        out = null;
        FilePaths.deleteQuietly(temp);
    }
}
