package dev.felle.visuals.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

/**
 * Audio decoded by FFmpeg (MP3, WAV, FLAC, OGG, M4A, internet radio...) as a Minecraft audio stream. A reader thread
 * keeps a few seconds buffered, so the sound thread never waits on the decoder or the network: a stall on an internet
 * station plays silence instead of freezing every other sound.
 */
final class RadioStream implements AudioStream {
    static final int RATE = 48_000, FRAME_BYTES = 4;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 2, true, false);
    private final Process process;
    private final Object lock = new Object();
    private final byte[] ring;
    private int head, size;
    private boolean ended, closed;
    private long delivered;
    private final boolean live;

    RadioStream(List<String> command, boolean live) throws IOException {
        this.live = live;
        this.ring = new byte[RATE * FRAME_BYTES * (live ? 8 : 3)];
        process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        Thread reader = new Thread(this::fill, "FellesVisuals radio decoder");
        reader.setDaemon(true);
        reader.start();
    }

    /** FFmpeg decoding a file from {@code at} seconds, or a live station, to 48 kHz 16-bit stereo on stdout. */
    static List<String> command(String ffmpeg, String source, double at, boolean live) {
        List<String> command = new java.util.ArrayList<>(List.of(ffmpeg, "-nostdin", "-v", "error"));
        if (live) {
            command.addAll(List.of("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5",
                    "-protocol_whitelist", "http,https,tcp,tls,crypto,hls,file"));
        } else {
            command.addAll(List.of("-protocol_whitelist", "file"));
            if (at > 0.05) command.addAll(List.of("-ss", String.format(java.util.Locale.ROOT, "%.3f", at)));
        }
        command.addAll(List.of("-i", source, "-map", "0:a:0", "-vn", "-sn", "-dn",
                "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", Integer.toString(RATE), "pipe:1"));
        return command;
    }

    private void fill() {
        byte[] chunk = new byte[16 * 1024];
        try (InputStream input = process.getInputStream()) {
            while (true) {
                int read = input.read(chunk);
                if (read < 0) break;
                int offset = 0;
                synchronized (lock) {
                    while (offset < read) {
                        while (size == ring.length && !closed) lock.wait(250);
                        if (closed) return;
                        int tail = (head + size) % ring.length;
                        int n = Math.min(read - offset, Math.min(ring.length - size, ring.length - tail));
                        System.arraycopy(chunk, offset, ring, tail, n);
                        size += n;
                        offset += n;
                        lock.notifyAll();
                    }
                }
            }
        } catch (IOException | InterruptedException ignored) {
            // Closed, or FFmpeg stopped: what is buffered still plays.
        } finally {
            synchronized (lock) {
                ended = true;
                lock.notifyAll();
            }
        }
    }

    @Override public AudioFormat getFormat() { return FORMAT; }

    @Override
    public ByteBuffer read(int expectedSize) {
        // Whole buffers keep the usual amount of audio queued in OpenAL, so a lag spike never runs it dry.
        int wanted = Math.min(ring.length / 2, Math.max(FRAME_BYTES, expectedSize & ~(FRAME_BYTES - 1)));
        synchronized (lock) {
            long deadline = System.nanoTime() + 60_000_000L;
            // A file decodes far faster than it plays; only a network stall waits here, and only briefly.
            while (size < wanted && !ended && !closed) {
                long left = deadline - System.nanoTime();
                if (left <= 0) break;
                try { lock.wait(Math.max(1, left / 1_000_000L)); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
            }
            if (size < FRAME_BYTES) {
                if (ended || closed) return null;
                // Keep the source playing through a stall with a moment of silence.
                ByteBuffer silence = BufferUtils.createByteBuffer(live ? RATE * FRAME_BYTES / 10 : FRAME_BYTES * 256);
                return silence;
            }
            int n = Math.min(wanted, size) & ~(FRAME_BYTES - 1);
            ByteBuffer out = BufferUtils.createByteBuffer(n);
            int first = Math.min(n, ring.length - head);
            out.put(ring, head, first);
            if (first < n) out.put(ring, 0, n - first);
            out.flip();
            head = (head + n) % ring.length;
            size -= n;
            delivered += n;
            lock.notifyAll();
            return out;
        }
    }

    /** Seconds handed to the sound engine so far (a little ahead of what has been heard). */
    double seconds() {
        synchronized (lock) { return delivered / (double) (RATE * FRAME_BYTES); }
    }

    /** True once FFmpeg has finished and everything it decoded has been handed out. */
    boolean drained() {
        synchronized (lock) { return ended && size < FRAME_BYTES; }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        process.destroyForcibly();
    }
}
