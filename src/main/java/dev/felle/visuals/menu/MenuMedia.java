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
                Size size = checkedSize(reader.getWidth(0), reader.getHeight(0), limit);
                BufferedImage image = reader.read(0);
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

    private static Size checkedSize(int width, int height, int limit) throws IOException {
        if (width < 1 || height < 1 || width > limit || height > limit || (long) width * height > 40_000_000L)
            throw new IOException("Background exceeds the supported texture size");
        return new Size(width, height);
    }

    // FFmpeg emits a PAM header before every RGBA frame, including after video rotation.
    static Size readHeader(InputStream input, int limit) throws IOException {
        if (!line(input).equals("P7")) throw new IOException("Invalid video frame header");
        int width = 0, height = 0;
        for (int i = 0; i < 10; i++) {
            String field = line(input);
            if (field.equals("ENDHDR")) return checkedSize(width, height, limit);
            if (field.startsWith("WIDTH ")) width = Integer.parseInt(field.substring(6));
            if (field.startsWith("HEIGHT ")) height = Integer.parseInt(field.substring(7));
        }
        throw new IOException("Invalid video frame header");
    }

    private static String line(InputStream input) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            int value = input.read();
            if (value == -1) throw new EOFException("Could not decode animation");
            if (value == '\n') return text.toString();
            text.append((char) value);
        }
        throw new IOException("Invalid video frame header");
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

    static final class Playback implements AutoCloseable {
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        private Process decoder, audioDecoder;
        private SourceDataLine audioLine;
        private boolean closed;
        private Frame frame;

        Playback(Path file, int limit, boolean includeAudio) {
            Thread.startVirtualThread(() -> decode(file, limit, includeAudio));
        }

        private void decode(Path file, int limit, boolean includeAudio) {
            try {
                if (!Files.isRegularFile(file)) throw new IOException("Background file is missing");
                // May download FFmpeg first, so the open timeout only starts afterwards.
                String ffmpeg = FfmpegInstaller.command();
                CompletableFuture.delayedExecutor(20, TimeUnit.SECONDS).execute(() -> {
                    if (ready.completeExceptionally(new IOException("Animation took too long to open"))) close();
                });
                Process process;
                synchronized (this) {
                    if (closed) return;
                    if (includeAudio) Thread.startVirtualThread(() -> decodeAudio(file, ffmpeg));
                    try {
                        decoder = new ProcessBuilder(ffmpeg, "-nostdin", "-v", "error", "-stream_loop", "-1", "-re",
                                "-protocol_whitelist", "file", "-i", file.toAbsolutePath().toString(),
                                "-map", "0:v:0", "-an", "-fps_mode", "passthrough",
                                "-pix_fmt", "rgba", "-c:v", "pam", "-f", "image2pipe", "pipe:1")
                                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    } catch (IOException error) {
                        throw new IOException("Animation requires FFmpeg on PATH", error);
                    }
                    process = decoder;
                }
                try (var input = new java.io.BufferedInputStream(process.getInputStream(), 64 * 1024)) {
                    byte[] pixels = null;
                    while (true) {
                        Size size = readHeader(input, limit);
                        if (pixels == null || pixels.length != size.bytes()) pixels = new byte[size.bytes()];
                        if (input.readNBytes(pixels, 0, pixels.length) != pixels.length) throw new EOFException("Incomplete video frame");
                        synchronized (this) {
                            if (closed) return;
                            Frame previous = frame;
                            frame = new Frame(size, pixels);
                            pixels = previous == null ? null : previous.rgba();
                        }
                        ready.complete(null);
                    }
                }
            } catch (IOException | RuntimeException error) {
                ready.completeExceptionally(error);
            } finally {
                close();
            }
        }

        private void decodeAudio(Path file, String ffmpeg) {
            try {
                Process process;
                synchronized (this) {
                    if (closed) return;
                    audioDecoder = new ProcessBuilder(ffmpeg, "-nostdin", "-v", "error", "-stream_loop", "-1", "-re",
                            "-protocol_whitelist", "file", "-i", file.toAbsolutePath().toString(),
                            "-map", "0:a:0?", "-vn", "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", "44100", "pipe:1")
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    process = audioDecoder;
                }
                AudioFormat format = new AudioFormat(44100f, 16, 2, true, false);
                SourceDataLine line = AudioSystem.getSourceDataLine(format);
                line.open(format, 16384);
                synchronized (this) {
                    if (closed) {
                        line.close();
                        return;
                    }
                    audioLine = line;
                }
                line.start();
                try (var input = process.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int read;
                    // Whole blocks keep samples intact; a line rejects a write that splits a stereo frame.
                    while (!closed && (read = input.readNBytes(buf, 0, buf.length)) > 0) {
                        applyVolume(buf, read, MenuSettings.get().videoVolume);
                        line.write(buf, 0, read & ~3);
                    }
                }
            } catch (IOException | LineUnavailableException | IllegalArgumentException ignored) {
                // Silent fallback if no audio device or no audio stream.
            }
        }

        synchronized void show(java.util.function.Consumer<Frame> consumer, Frame previous) {
            if (frame != null && frame != previous) consumer.accept(frame);
        }

        @Override public synchronized void close() {
            closed = true;
            if (decoder != null) decoder.destroyForcibly();
            if (audioDecoder != null) audioDecoder.destroyForcibly();
            if (audioLine != null) {
                audioLine.stop();
                audioLine.close();
            }
            frame = null;
            ready.completeExceptionally(new IOException("Animation closed"));
        }
    }
}
