package dev.felle.visuals.menu;

import java.awt.image.BufferedImage;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

final class MenuMedia {
    private MenuMedia() {}

    record Size(int width, int height) {
        int bytes() { return Math.multiplyExact(Math.multiplyExact(width, height), 4); }
    }

    record Frame(Size size, byte[] rgba) {}

    static boolean animated(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".gif") || name.endsWith(".mp4") || name.endsWith(".webm")
                || name.endsWith(".mov") || name.endsWith(".mkv");
    }

    static Frame readImage(Path file, int limit) throws IOException {
        try (var input = Files.newInputStream(file); var stream = ImageIO.createImageInputStream(input)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unsupported image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true);
                int sourceWidth = reader.getWidth(0), sourceHeight = reader.getHeight(0);
                // 4K and larger pictures load at full detail up to the GPU's limit; beyond it they are read at a
                // fraction of their pixels instead of being refused.
                int step = subsampling(sourceWidth, sourceHeight, limit);
                var param = reader.getDefaultReadParam();
                if (step > 1) param.setSourceSubsampling(step, step, 0, 0);
                BufferedImage image = reader.read(0, param);
                Size size = checkedSize(image.getWidth(), image.getHeight(), limit);
                byte[] pixels = new byte[size.bytes()];
                var rgba = ByteBuffer.wrap(pixels).asIntBuffer();
                int[] row = new int[size.width()];
                for (int y = 0; y < size.height(); y++) {
                    image.getRGB(0, y, row.length, 1, row, 0, row.length);
                    for (int pixel : row) rgba.put(Integer.rotateLeft(pixel, 8));
                }
                return new Frame(size, pixels);
            } finally {
                reader.dispose();
            }
        }
    }

    /** How many source pixels to step over so a picture fits the texture limit and 40 megapixels. */
    static int subsampling(int width, int height, int limit) {
        if (width < 1 || height < 1) return 1;
        int step = Math.max(1, Math.max(ceilDiv(width, limit), ceilDiv(height, limit)));
        while ((long) (width / step) * (height / step) > 40_000_000L) step++;
        return step;
    }

    private static int ceilDiv(int value, int by) { return by <= 0 ? 1 : (value + by - 1) / by; }

    private static Size checkedSize(int width, int height, int limit) throws IOException {
        if (width < 1 || height < 1 || width > limit || height > limit || (long) width * height > 40_000_000L)
            throw new IOException("Background exceeds the supported texture size");
        return new Size(width, height);
    }

    // FFmpeg emits a PAM header before every RGBA frame, including after video rotation.
    static Size readHeader(InputStream input, int limit) throws IOException {
        int[] size = PamFrames.readHeader(input, limit);
        return checkedSize(size[0], size[1], limit);
    }

    /** Scales 16-bit little-endian samples in place. The slider value is squared so that it sounds even. */
    static void applyVolume(byte[] pcm, int length, float volume) {
        float gain = Math.clamp(volume, 0f, 1f);
        gain *= gain;
        if (gain == 1f) return;
        for (int i = 0; i + 1 < length; i += 2) {
            int sample = (short) ((pcm[i] & 0xFF) | pcm[i + 1] << 8);
            sample = (int) (sample * gain);
            pcm[i] = (byte) sample;
            pcm[i + 1] = (byte) (sample >> 8);
        }
    }

    /**
     * A looping video, decoded by FFmpeg at the size it is shown at and paced by the clock. When the computer cannot
     * decode fast enough, it lowers the frame rate and then the resolution and carries on from the same moment,
     * so the video never falls into slow motion.
     */
    static final class Playback implements AutoCloseable {
        /** Above this many pixels a frame, 60 fps costs more to copy than it shows; the rate is capped at 30. */
        private static final long HEAVY_PIXELS = 2560L * 1440L;
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        private Process decoder, audioDecoder;
        private volatile SourceDataLine audioLine;
        private volatile boolean closed;
        private final CompletableFuture<Void> firstUpload = new CompletableFuture<>();
        private final CompletableFuture<Void> audioStarted = new CompletableFuture<>();
        private long silentOrigin, lastPosition, advancedAt;

        // Only the video thread reads this clock. Sound-card time excludes queued, unplayed samples.
        private long position() {
            long now = System.nanoTime();
            SourceDataLine line = audioLine;
            if (line != null && line.isOpen()) {
                long played = line.getMicrosecondPosition() * 1000L;
                if (played > lastPosition) {
                    lastPosition = played;
                    advancedAt = now;
                }
                if (now - advancedAt < 1_000_000_000L) {
                    silentOrigin = now - lastPosition;
                    return lastPosition;
                }
                // A disconnected device must not freeze the menu.
                line.close();
            }
            return now - silentOrigin;
        }
        private Frame frame;
        private volatile String quality = "";

        /** Where the FFmpeg command comes from; tests pass one on PATH instead of the game's own. */
        interface Ffmpeg { String command() throws IOException; }

        private final Ffmpeg ffmpegSource;

        Playback(Path file, int limit, boolean includeAudio, int outWidth, int outHeight) {
            this(file, limit, includeAudio, outWidth, outHeight, FfmpegInstaller::command);
        }

        Playback(Path file, int limit, boolean includeAudio, int outWidth, int outHeight, Ffmpeg ffmpeg) {
            this.ffmpegSource = ffmpeg;
            Thread.startVirtualThread(() -> decode(file, limit, includeAudio, outWidth, outHeight));
        }

        /** The size and rate being decoded, for the settings page. */
        String quality() { return quality; }

        private void decode(Path file, int limit, boolean includeAudio, int outWidth, int outHeight) {
            try {
                if (!Files.isRegularFile(file)) throw new IOException("Background file is missing");
                // May download FFmpeg first, so the open timeout only starts afterwards.
                String ffmpeg = ffmpegSource.command();
                CompletableFuture.delayedExecutor(20, TimeUnit.SECONDS).execute(() -> {
                    if (ready.completeExceptionally(new IOException("Animation took too long to open"))) close();
                });
                VideoProbe probe;
                try {
                    probe = VideoProbe.of(ffmpeg, file);
                } catch (IOException error) {
                    // Some containers (an animated GIF on an old build) describe themselves oddly; decode at the window size.
                    probe = new VideoProbe(Math.max(2, outWidth), Math.max(2, outHeight), VideoProbe.FALLBACK_FPS, 0);
                }
                synchronized (this) {
                    if (closed) return;
                    if (includeAudio) Thread.startVirtualThread(() -> decodeAudio(file, ffmpeg));
                    else audioStarted.complete(null);
                }
                int[] size = VideoProbe.coverSize(probe.width(), probe.height(), Math.max(2, outWidth), Math.max(2, outHeight), limit);
                double fps = Math.min(probe.fps(), (long) size[0] * size[1] > HEAVY_PIXELS ? 30 : 60);
                long offset = 0;
                double start = 0;
                // Each pass decodes until it falls too far behind, then the next starts lighter at the same moment.
                for (int attempt = 0; ; attempt++) {
                    quality = size[0] + "x" + size[1] + " at " + Math.round(fps) + " fps";
                    double behind = play(ffmpeg, file, size, fps, start, offset, limit);
                    if (behind < 0) return;
                    if (attempt >= 4) throw new IOException("This computer can't decode the video fast enough");
                    if (fps > 24) fps = Math.max(24, fps / 2);
                    else size = new int[] {Math.max(2, (int) (size[0] * 0.7) & ~1), Math.max(2, (int) (size[1] * 0.7) & ~1)};
                    offset = position();
                    double elapsed = offset / 1e9;
                    start = probe.seconds() > 0.5 ? elapsed % probe.seconds() : 0;
                }
            } catch (IOException | RuntimeException error) {
                ready.completeExceptionally(error);
            } finally {
                close();
            }
        }

        /**
         * Shows frames on time until closed (returns -1) or until the decoder has fallen a second behind the clock
         * (returns how far behind). Frames that arrive late are skipped rather than shown late.
         */
        private double play(String ffmpeg, Path file, int[] size, double fps, double start, long offset, int limit) throws IOException {
            Process process;
            // Frames travel over a loopback socket: a Windows process pipe moves only ~50 MB/s (4 KB at a time),
            // which held a 1080p video to six frames a second and caused the old slow motion. Loopback moves >1 GB/s.
            try (var server = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
                synchronized (this) {
                    if (closed) return -1;
                    var command = new java.util.ArrayList<>(java.util.List.of(ffmpeg, "-nostdin", "-v", "error",
                            // Hardware decoding when the GPU offers it; FFmpeg falls back to the CPU by itself.
                            "-hwaccel", "auto", "-stream_loop", "-1"));
                    if (start > 0.001) command.addAll(java.util.List.of("-ss", String.format(Locale.ROOT, "%.3f", start)));
                    command.addAll(java.util.List.of("-protocol_whitelist", "file", "-i", file.toAbsolutePath().toString(),
                            "-map", "0:v:0", "-an", "-sn",
                            "-vf", String.format(Locale.ROOT, "fps=fps=%.6f:start_time=0,scale=%d:%d:flags=bilinear", fps, size[0], size[1]),
                            "-pix_fmt", "rgba", "-c:v", "pam", "-f", "image2pipe",
                            "tcp://127.0.0.1:" + server.getLocalPort()));
                    try {
                        decoder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD)
                                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                    } catch (IOException error) {
                        throw new IOException("Animation requires FFmpeg on PATH", error);
                    }
                    process = decoder;
                }
                server.setSoTimeout(15_000);
                java.net.Socket socket;
                try {
                    socket = server.accept();
                } catch (java.net.SocketTimeoutException timeout) {
                    synchronized (this) { if (closed) return -1; }
                    throw new IOException("FFmpeg could not open the video");
                }
                try (socket; var input = new java.io.BufferedInputStream(socket.getInputStream(), 1 << 20)) {
                    return receive(input, process, fps, limit, offset);
                }
            } catch (IOException error) {
                synchronized (this) { if (closed) return -1; }
                throw error;
            }
        }

        private double receive(java.io.InputStream input, Process process, double fps, int limit, long offset) throws IOException {
            long interval = (long) (1e9 / fps);
            long shownAt = 0;
            int lateRun = 0;
            byte[] pixels = null;
            for (long index = 0; ; index++) {
                Size decoded = readHeader(input, limit);
                if (pixels == null || pixels.length != decoded.bytes()) pixels = new byte[decoded.bytes()];
                if (input.readNBytes(pixels, 0, pixels.length) != pixels.length) throw new EOFException("Incomplete video frame");
                if (index == 1 && offset == 0) {
                    firstUpload.join();
                    audioStarted.completeOnTimeout(null, 2, TimeUnit.SECONDS).join();
                    silentOrigin = advancedAt = System.nanoTime();
                }
                long due = offset + Math.round(index * 1e9 / fps);
                long now = index == 0 && offset == 0 ? 0 : position();
                while (!closed && now < due) {
                    java.util.concurrent.locks.LockSupport.parkNanos(Math.min(due - now, 5_000_000L));
                    now = position();
                }
                if (now - due > 2 * interval) {
                    // Behind the clock: a whole second behind means this size or rate is too heavy for the computer.
                    if (++lateRun > Math.max(8, fps) && now - due > 1_000_000_000L) {
                        synchronized (this) { if (closed) return -1; }
                        process.destroyForcibly();
                        return (now - due) / 1e9;
                    }
                    // Skip late frames to catch up, but never leave the picture frozen for long.
                    if (now - shownAt < 100_000_000L) continue;
                } else lateRun = 0;
                synchronized (this) {
                    if (closed) return -1;
                    Frame previous = frame;
                    frame = new Frame(decoded, pixels);
                    pixels = previous == null || previous.rgba().length != pixels.length ? null : previous.rgba();
                }
                shownAt = now;
                ready.complete(null);
            }
        }

        private void decodeAudio(Path file, String ffmpeg) {
            try {
                Process process;
                synchronized (this) {
                    if (closed) return;
                    audioDecoder = new ProcessBuilder(ffmpeg, "-nostdin", "-v", "error", "-stream_loop", "-1",
                            "-protocol_whitelist", "file", "-i", file.toAbsolutePath().toString(),
                            "-map", "0:a:0", "-vn", // Correct AAC priming gaps at each wrap instead of accumulating 100 ms of skew.
                            "-af", "aresample=44100:async=1:first_pts=0:min_hard_comp=0.001", "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", "44100", "pipe:1")
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    process = audioDecoder;
                }
                AudioFormat format = new AudioFormat(44100f, 16, 2, true, false);
                try (var input = process.getInputStream()) {
                    byte[] buf = new byte[2048];
                    int read = input.readNBytes(buf, 0, buf.length);
                    if (read < 4 || closed) return;
                    var eq = new dev.felle.visuals.audio.MenuEqualizer();
                    try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                        line.open(format, 8192);
                        // Decode ahead, but do not start a pending track over the previous background.
                        firstUpload.join();
                        synchronized (this) {
                            if (closed || audioStarted.isDone()) return;
                            audioLine = line;
                            line.start();
                        }
                        do {
                            eq.process(buf, read);
                            applyVolume(buf, read, MenuSettings.get().videoVolume);
                            if (line.write(buf, 0, read & ~3) <= 0) break;
                            audioStarted.complete(null);
                        } while (!closed && (read = input.readNBytes(buf, 0, buf.length)) >= 4);
                    }
                }
            } catch (IOException | LineUnavailableException | IllegalArgumentException | IllegalStateException ignored) {
                // Silent fallback if no audio device or no audio stream.
            } finally {
                audioLine = null;
                audioStarted.complete(null);
                if (audioDecoder != null) audioDecoder.destroyForcibly();
            }
        }

        synchronized void show(java.util.function.Consumer<Frame> consumer, Frame previous) {
            if (frame != null && frame != previous) {
                consumer.accept(frame);
                firstUpload.complete(null);
            }
        }

        @Override public synchronized void close() {
            closed = true;
            firstUpload.complete(null);
            audioStarted.complete(null);
            if (decoder != null) decoder.destroyForcibly();
            if (audioDecoder != null) audioDecoder.destroyForcibly();
            SourceDataLine line = audioLine;
            if (line != null) line.close();
            frame = null;
            ready.completeExceptionally(new IOException("Animation closed"));
        }
    }
}
