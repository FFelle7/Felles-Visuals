package dev.felle.visuals.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What FFmpeg says about a video before decoding it: picture size, frame rate and length. FFmpeg prints this for
 * {@code ffmpeg -i file} (and then exits, as no output is named), so no separate ffprobe is needed.
 */
public record VideoProbe(int width, int height, double fps, double seconds) {
    /** Used when FFmpeg reports no rate (some WebM and screen recordings). */
    public static final double FALLBACK_FPS = 30;
    private static final Pattern VIDEO = Pattern.compile("Stream #[^\\n]*?Video:[^\\n]*");
    private static final Pattern SIZE = Pattern.compile("[ ,](\\d{2,5})x(\\d{2,5})[ ,\\[]");
    private static final Pattern FPS = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)(k?) (fps|tbr)");
    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d{2}):(\\d{2}(?:\\.\\d+)?)");
    private static final Pattern ROTATE = Pattern.compile("(?:rotate\\s*:\\s*|rotation of )(-?\\d+(?:\\.\\d+)?)");

    /** Reads FFmpeg's description of the file; sizes are as displayed (after any rotation). */
    public static VideoProbe parse(String text) throws IOException {
        Matcher stream = VIDEO.matcher(text);
        if (!stream.find()) throw new IOException("No video stream found");
        String line = stream.group();
        Matcher size = SIZE.matcher(line + " ");
        if (!size.find()) throw new IOException("Unknown video size");
        int width = Integer.parseInt(size.group(1)), height = Integer.parseInt(size.group(2));
        double fps = 0;
        Matcher rate = FPS.matcher(line);
        while (rate.find()) {
            double value = Double.parseDouble(rate.group(1)) * (rate.group(2).isEmpty() ? 1 : 1000);
            // fps is the stream's own rate; tbr is only a guess, used when fps is missing.
            if (rate.group(3).equals("fps") || fps == 0) fps = value;
            if (rate.group(3).equals("fps")) break;
        }
        if (!(fps > 0.5 && fps < 1000)) fps = FALLBACK_FPS;
        double seconds = 0;
        Matcher duration = DURATION.matcher(text);
        if (duration.find()) {
            seconds = Integer.parseInt(duration.group(1)) * 3600 + Integer.parseInt(duration.group(2)) * 60
                    + Double.parseDouble(duration.group(3));
        }
        Matcher rotate = ROTATE.matcher(text);
        if (rotate.find()) {
            long quarter = Math.round(Double.parseDouble(rotate.group(1)) / 90.0);
            if (Math.floorMod(quarter, 2) == 1) { int t = width; width = height; height = t; }
        }
        if (width < 1 || height < 1) throw new IOException("Unknown video size");
        return new VideoProbe(width, height, fps, seconds);
    }

    /** Runs {@code ffmpeg -i file} and parses what it prints. Blocks for a moment; never call it on the render thread. */
    public static VideoProbe of(String ffmpeg, Path file) throws IOException {
        Process process = new ProcessBuilder(ffmpeg, "-nostdin", "-hide_banner", "-protocol_whitelist", "file",
                "-i", file.toAbsolutePath().toString())
                .redirectErrorStream(true).start();
        try (var output = process.getInputStream()) {
            byte[] text = output.readNBytes(256 * 1024);
            process.waitFor(5, TimeUnit.SECONDS);
            return parse(new String(text, StandardCharsets.UTF_8));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while reading the video");
        } finally {
            process.destroyForcibly();
        }
    }

    /**
     * The decode size for an output of {@code outW x outH} pixels: just large enough to cover it, keeping the
     * video's shape, and never larger than the video itself. Even numbers, as most encoders and scalers want.
     */
    public static int[] coverSize(int width, int height, int outW, int outH, int limit) {
        double scale = Math.min(1.0, Math.max((double) outW / width, (double) outH / height));
        scale = Math.min(scale, Math.min((double) limit / width, (double) limit / height));
        int w = Math.max(2, (int) Math.round(width * scale) & ~1), h = Math.max(2, (int) Math.round(height * scale) & ~1);
        return new int[] {w, h};
    }
}
