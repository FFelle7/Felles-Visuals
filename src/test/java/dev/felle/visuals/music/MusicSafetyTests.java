package dev.felle.visuals.music;

import com.mojang.blaze3d.platform.NativeImage;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LrclibClient;
import dev.felle.visuals.music.lyrics.LyricsCache;
import dev.felle.visuals.music.lyrics.LyricsService;
import dev.felle.visuals.music.media.MediaSession;
import dev.felle.visuals.music.media.MediaSessionProvider;
import dev.felle.visuals.music.render.AlbumArtTexture;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/** Focused, fully local regressions for native image bounds and music worker ownership. */
public final class MusicSafetyTests {
    private static final int COLOR = 0xFF2468AC;

    public static void main(String[] args) throws Exception {
        thinAndPartialArtwork();
        oversizedArtwork();
        boundedHttpBody();
        rapidMusicToggles();
        System.out.println("Music safety tests passed: 4");
    }

    private static void thinAndPartialArtwork() throws Exception {
        for (int[] dimensions : List.of(new int[] {1, 1024}, new int[] {1024, 1},
                new int[] {2, 1025}, new int[] {1025, 2})) {
            try (NativeImage image = decode(png(dimensions[0], dimensions[1]))) {
                check(image != null, "Thin artwork must decode: " + dimensions[0] + "x" + dimensions[1]);
                check(image.getWidth() <= 128 && image.getHeight() <= 128, "Downscaled texture bounds");
                check(image.getPixel(image.getWidth() - 1, image.getHeight() - 1) == COLOR,
                        "Thin artwork's final pixel must have the correct color");
            }
        }
        BufferedImage source = solidImage(129, 129);
        source.setRGB(128, 128, 0xFFFF0000);
        try (NativeImage image = decode(png(source))) {
            check(image != null && image.getWidth() == 65 && image.getHeight() == 65,
                    "Partial final blocks must be retained");
            check(image.getPixel(64, 64) == 0xFFFF0000, "Final corner must not be cropped");
        }
    }

    private static void oversizedArtwork() throws Exception {
        check(decode(png(4097, 1)) == null, "Reject artwork exceeding the axis limit");
        check(decode(png(4096, 1025)) == null, "Reject artwork exceeding the decoded pixel limit");
        check(decode(new byte[0]) == null, "Reject empty artwork");
        check(decode(new byte[4 * 1024 * 1024 + 1]) == null, "Reject oversized encoded artwork");
    }

    private static void boundedHttpBody() throws Exception {
        Method reader = LrclibClient.class.getDeclaredMethod("readBoundedBody", InputStream.class);
        reader.setAccessible(true);
        CountingStream small = new CountingStream("hello".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        check(invoke(reader, small).equals("hello") && small.closed, "Successful HTTP bodies must close");
        CountingStream exact = new CountingStream(new byte[2_000_000]);
        check(((String) invoke(reader, exact)).length() == 2_000_000 && exact.closed, "Allow the size boundary");
        CountingStream large = new CountingStream(new byte[2_000_128]);
        try {
            invoke(reader, large);
            throw new AssertionError("Oversized HTTP body must fail");
        } catch (IOException expected) {
            check(large.closed && large.read == 2_000_001, "Reject and close without reading the entire body");
        }
        boolean[] closed = {false};
        InputStream failed = new InputStream() {
            @Override public int read() throws IOException { throw new IOException("Test read failure"); }
            @Override public void close() { closed[0] = true; }
        };
        try {
            invoke(reader, failed);
            throw new AssertionError("Read failure must propagate");
        } catch (IOException expected) {
            check(closed[0], "Failed HTTP bodies must close");
        }
    }

    private static void rapidMusicToggles() throws Exception {
        Path directory = Files.createTempDirectory("felles-music-safety-");
        CountDownLatch firstPoll = new CountDownLatch(1), releaseFirst = new CountDownLatch(1);
        CountDownLatch secondPoll = new CountDownLatch(1), releaseSecond = new CountDownLatch(1), secondClosed = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger(), open = new AtomicInteger(), maxOpen = new AtomicInteger();
        AtomicInteger operations = new AtomicInteger(), maxOperations = new AtomicInteger(), pollCount = new AtomicInteger();
        Set<Thread> owners = ConcurrentHashMap.newKeySet();
        ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
        LyricsService lyrics = new LyricsService(new LrclibClient(uri -> {
            throw new AssertionError("This regression must stay offline");
        }), new LyricsCache(directory.resolve("cache"), 1, 1, 1000, System::currentTimeMillis),
                System::currentTimeMillis, Thread::sleep);
        MusicVisualizerManager manager = new MusicVisualizerManager(() -> {
            int id = created.incrementAndGet();
            Thread owner = Thread.currentThread();
            owners.add(owner);
            maxOpen.accumulateAndGet(open.incrementAndGet(), Math::max);
            return new MediaSessionProvider() {
                private boolean closed;
                private void checkOwner() {
                    if (Thread.currentThread() != owner) errors.add("Provider used from a different thread");
                    if (closed) errors.add("Provider used after close");
                }
                private void enter() {
                    checkOwner();
                    maxOperations.accumulateAndGet(operations.incrementAndGet(), Math::max);
                }
                @Override public boolean isSupported() { checkOwner(); return true; }
                @Override public String status() { checkOwner(); return "Test provider"; }
                @Override public List<MediaSession> poll() {
                    enter();
                    try {
                        pollCount.incrementAndGet();
                        (id == 1 ? firstPoll : secondPoll).countDown();
                        try {
                            if (!(id == 1 ? releaseFirst : releaseSecond).await(3, TimeUnit.SECONDS))
                                errors.add("Timed out waiting for release");
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            errors.add("Unexpected interrupt");
                        }
                        return List.of();
                    } finally { operations.decrementAndGet(); }
                }
                @Override public void close() {
                    enter();
                    try {
                        closed = true;
                        open.decrementAndGet();
                        if (id == 2) secondClosed.countDown();
                    } finally { operations.decrementAndGet(); }
                }
            };
        }, lyrics, System::currentTimeMillis);
        try {
            var field = MusicVisualizerManager.class.getDeclaredField("poller");
            field.setAccessible(true);
            var poller = (ScheduledThreadPoolExecutor) field.get(manager);
            MusicVisualizerConfig settings = new MusicVisualizerConfig();
            manager.applyConfig(settings);
            check(manager.snapshot().sourceStatus().equals("Music visualizer is off") && !manager.snapshot().hasTrack(),
                    "A disabled first launch should report off");
            check(created.get() == 0 && poller.getPoolSize() == 0 && poller.getQueue().isEmpty(),
                    "Disabled settings started detection");
            settings.enabled = true;
            settings.showLyrics = false;
            settings.showHud = false;
            manager.applyConfig(settings);
            check(firstPoll.await(2, TimeUnit.SECONDS), "First provider must start");
            check(manager.snapshot().sourceStatus().equals("Looking for music…"), "Enabled detection should be looking");
            for (int i = 0; i < 16; i++) {
                settings.enabled = false;
                manager.applyConfig(settings);
                settings.enabled = true;
                manager.applyConfig(settings);
            }
            // The client completed every toggle while the original provider was still blocked.
            check(created.get() == 1, "Restart must wait for queued provider cleanup");
            releaseFirst.countDown();
            check(secondPoll.await(2, TimeUnit.SECONDS), "Latest enable must restart polling");
            check(manager.snapshot().sourceStatus().equals("Looking for music…"),
                    "A late result from the old provider replaced the new session");
            settings.enabled = false;
            manager.applyConfig(settings);
            check(manager.snapshot().sourceStatus().equals("Music visualizer is off"), "Disable must take effect immediately");
            releaseSecond.countDown();
            check(secondClosed.await(2, TimeUnit.SECONDS), "Disable must release the active provider");
            manager.close();
            check(poller.awaitTermination(2, TimeUnit.SECONDS), "Poller must stop");
            check(created.get() == 2 && pollCount.get() == 2, "Superseded generations must not poll or restart");
            check(owners.size() == 1 && maxOpen.get() == 1 && maxOperations.get() == 1,
                    "Provider lifetime and operations must stay on one thread without overlap");
            check(open.get() == 0 && errors.isEmpty(), "Provider ownership failures: " + errors);
            check(manager.snapshot().sourceStatus().equals("Music visualizer is off"), "Closed manager must stay off");
        } finally {
            releaseFirst.countDown();
            releaseSecond.countDown();
            manager.close();
            Files.deleteIfExists(directory);
        }
    }

    private static BufferedImage solidImage(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[width];
        java.util.Arrays.fill(row, COLOR);
        for (int y = 0; y < height; y++) image.setRGB(0, y, width, 1, row, 0, width);
        return image;
    }

    private static byte[] png(int width, int height) throws IOException { return png(solidImage(width, height)); }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        check(ImageIO.write(image, "png", bytes), "PNG encoder available");
        return bytes.toByteArray();
    }

    private static NativeImage decode(byte[] bytes) throws Exception {
        Method decoder = AlbumArtTexture.class.getDeclaredMethod("decode", byte[].class);
        decoder.setAccessible(true);
        return (NativeImage) invoke(decoder, (Object) bytes);
    }

    private static Object invoke(Method method, Object... arguments) throws Exception {
        try { return method.invoke(null, arguments); }
        catch (InvocationTargetException wrapped) {
            if (wrapped.getCause() instanceof Exception error) throw error;
            if (wrapped.getCause() instanceof Error error) throw error;
            throw wrapped;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class CountingStream extends ByteArrayInputStream {
        private int read;
        private boolean closed;
        CountingStream(byte[] bytes) { super(bytes); }
        @Override public synchronized int read(byte[] bytes, int offset, int length) {
            int count = super.read(bytes, offset, length);
            if (count > 0) read += count;
            return count;
        }
        @Override public void close() { closed = true; }
    }
}
