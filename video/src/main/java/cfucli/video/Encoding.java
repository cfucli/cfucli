package cfucli.video;

import module java.base;

/** Choosing the encoder (the best that opens, the reasons for the others written into the result) and drawing words
 *  without ever letting a stuck font system stop a recording. */
final class Encoding {

    static final ExecutorService WORDS = Executors.newSingleThreadExecutor(r -> Thread.ofPlatform().daemon().name("video words").unstarted(r));
    static volatile boolean wordsBroken;

    static Encoder open(VideoOptions options, int width, int height, VideoResult result) {
        var folder = VideoFiles.folder(options.folder());
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            throw new IllegalStateException("cannot make the folder " + folder + ": " + e.getMessage(), e);
        }
        var at = Instant.now();
        var tried = new ArrayList<String>();
        for (var kind : Encoder.order(options.encoder())) {
            var file = VideoFiles.name(folder, at, options.role(), Encoder.extension(kind));
            try {
                var encoder = Encoder.open(kind, file, width, height, Math.max(1, Math.min(30, options.fps() == null ? 8 : options.fps())));
                result.notes(String.join("; ", tried));
                return encoder;
            } catch (RuntimeException | LinkageError e) {
                tried.add(kind + " not used: " + e.getMessage());
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                }
            }
        }
        throw new IllegalStateException("no encoder could open a file: " + String.join("; ", tried));
    }

    /** Draws on a thread of its own and waits fifteen seconds at most (the first font load on macOS takes several, D9);
     *  a font system that hangs (it has happened to AWT
     *  inside other toolkits) costs the words of this recording, never the recording. */
    static Layer words(Supplier<Layer> draw) {
        if (wordsBroken) return null;
        var f = WORDS.submit(draw::get);
        try {
            return f.get(15, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            wordsBroken = true;
            System.err.println("[video] drawing the caption took too long; this recording goes on without words");
            return null;
        } catch (ExecutionException e) {
            System.err.println("[video] cannot draw the caption: " + e.getCause());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private Encoding() {}
}
