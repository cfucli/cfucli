package cfucli.video;

import module java.base;

/** Records this machine's main screen to one video file on a thread of its own, until stopped or out of time.
 *  {@link #start} returns once the file is open, or throws saying why no encoder could open one. */
public final class VideoRecorder {

    final VideoOptions options;
    final Supplier<Screen> source;
    final Narration narration = new Narration();
    final MediaClock clock = new MediaClock();
    final VideoResult result = new VideoResult();
    final CompletableFuture<Void> opened = new CompletableFuture<>();
    final CompletableFuture<VideoResult> finished = new CompletableFuture<>();
    final Thread thread;
    volatile boolean stopping;
    volatile Layer caption;
    volatile TitleCard title;
    volatile int width, height;
    Path marker;

    VideoRecorder(VideoOptions options, Supplier<Screen> source) {
        this.source = source;
        this.options = options;
        this.thread = Thread.ofPlatform().daemon().name("video recorder").unstarted(this::run);
    }

    public static VideoRecorder start(VideoOptions options) {
        return start(options, Screen::open);
    }

    /** Records to exactly {@code out} (an .mp4), whatever the options say about folder and name. */
    public static VideoRecorder start(Path out, VideoOptions options) {
        return start(options.file(out.toString()), Screen::open);
    }

    /** As {@link #start(VideoOptions)} but the frames come from {@code source}: a synthetic screen in a test. */
    public static VideoRecorder start(VideoOptions options, Supplier<Screen> source) {
        var r = new VideoRecorder(options, source);
        r.thread.start();
        try {
            r.opened.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException re ? re : new IllegalStateException(e.getCause());
        } catch (TimeoutException e) {
            r.stopping = true;
            throw new IllegalStateException("the recording did not start within 60 s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
        return r;
    }

    void run() {
        Screen screen;
        Encoder encoder;
        try {
            screen = crop(source.get());
        } catch (RuntimeException e) {
            opened.completeExceptionally(new IllegalStateException("cannot read the screen: " + e.getMessage(), e));
            return;
        }
        var half = options.maxWidth() != null && options.maxWidth() > 0 && screen.width() > options.maxWidth();
        width = half ? Shot.even(screen.width() / 2) : screen.width();
        height = half ? Shot.even(screen.height() / 2) : screen.height();
        try {
            encoder = Encoding.open(options, width, height, result);
        } catch (RuntimeException e) {
            screen.close();
            opened.completeExceptionally(e);
            return;
        }
        result.file(encoder.file().toString()).encoder(encoder.kind()).capture(screen.kind()).width(width).height(height)
              .fps(fps()).startedAt(Instant.now().toString());
        clock.start();
        if (options.title() != null && !options.title().isBlank()) title(options.title(), options.titleSeconds());
        if (options.caption() != null && !options.caption().isBlank()) caption(options.caption());
        marker = RecordingMarker.write(result.file());
        opened.complete(null);
        try {
            loop(screen, encoder, half);
        } finally {
            finish(screen, encoder);
        }
    }

    void loop(Screen screen, Encoder encoder, boolean half) {
        var full = Shot.blank(screen.width(), screen.height());
        var out = half ? Shot.blank(width, height) : full;
        var period = 1_000_000_000L / fps();
        var limit = Duration.ofMinutes(options.maxMinutes() == null ? 240 : options.maxMinutes()).toNanos();
        var failures = 0;
        for (var slot = 0L; !stopping; ) {
            if (clock.paused()) {
                LockSupport.parkNanos(20_000_000L);
                continue;
            }
            var now = clock.now();
            if (now > limit) break;
            try {
                screen.grab(full);
                if (half) Pixels.half(full, out);
                var card = title;
                for (var layer : new Layer[]{caption, card == null ? null : card.at(now)}) if (layer != null) layer.blend(out, now);
                encoder.frame(out, now);
                result.frames(result.frames() + 1).seconds(now / 1e9);
                failures = 0;
            } catch (RuntimeException e) {
                if (++failures >= 10) {
                    result.error("stopped after repeated failures: " + e.getMessage());
                    break;
                }
            }
            slot = Math.max(slot + 1, clock.now() / period + 1);
            for (var wait = slot * period - clock.now(); wait > 0 && !stopping && !clock.paused(); wait = slot * period - clock.now())
                LockSupport.parkNanos(Math.min(wait, 50_000_000L));
        }
    }

    void finish(Screen screen, Encoder encoder) {
        try {
            if (encoder.audio() && result.frames() > 0) encoder.narrate(narration, (long) (result.seconds() * 1e9) + 1_000_000_000L / fps());
        } catch (RuntimeException e) {
            result.error(Objects.requireNonNullElse(result.error(), "the narration could not be added: " + e.getMessage()));
        }
        try {
            encoder.close();
        } catch (RuntimeException e) {
            result.error(Objects.requireNonNullElse(result.error(), "the file could not be finished: " + e.getMessage()));
        }
        screen.close();
        RecordingMarker.remove(marker);
        var file = Path.of(result.file());
        try {
            if (result.frames() == 0) {
                Files.deleteIfExists(file);
                result.error(Objects.requireNonNullElse(result.error(), "no frame was recorded"));
            } else result.bytes(Files.size(file));
        } catch (IOException ignored) {
        }
        finished.complete(result);
    }

    /** Leaves the time from now until {@link #resume()} out of the file: no frames, and narration is placed on the shortened clock. */
    public void pause() {
        clock.pause();
    }

    public void resume() {
        clock.resume();
    }

    public boolean paused() {
        return clock.paused();
    }

    /** Lays this WAV (16-bit PCM, any rate) on the narration track starting at the current point of the recording. */
    public void addNarration(Path wav) {
        if (!Boolean.TRUE.equals(options.audio())) throw new IllegalStateException("the recording was started without audio(true)");
        narration.add(clock.now(), Wav.read(wav));
    }

    Screen crop(Screen screen) {
        var w = options.cropWidth();
        var h = options.cropHeight();
        return w == null || h == null || options.cropX() == null || options.cropY() == null ? screen
                : new RegionScreen(screen, options.cropX(), options.cropY(), w, h);
    }

    int fps() {
        return Math.max(1, Math.min(30, options.fps() == null ? 8 : options.fps()));
    }

    /** Asks the thread to finish the file, and waits for it (a minute at most). */
    public VideoResult stop() {
        stopping = true;
        try {
            return finished.get(90, TimeUnit.SECONDS);
        } catch (Exception e) {
            return result.error("the recording did not finish in time");
        }
    }

    public boolean running() {
        return !finished.isDone();
    }

    /** Called once when the file is finished, on the recorder's thread. */
    public void onFinish(Consumer<VideoResult> then) {
        finished.thenAcceptAsync(then);
    }

    public VideoResult status() {
        return result;
    }

    /** A card over the whole frame for {@code seconds}, counted from the first frame it is in (D9). */
    public void title(String text, Integer seconds) {
        var layer = text == null || text.isBlank() ? null : Encoding.words(() -> Words.title(text, width, height, Long.MAX_VALUE));
        title = layer == null ? null : new TitleCard(layer, Duration.ofSeconds(seconds == null ? 5 : seconds));
    }

    /** The bar along the bottom; blank removes it. */
    public void caption(String text) {
        caption = text == null || text.isBlank() ? null : Encoding.words(() -> Words.caption(text, width, height));
    }
}
