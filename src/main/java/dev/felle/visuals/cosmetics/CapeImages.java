package dev.felle.visuals.cosmetics;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Turns any picture (PNG, JPG, BMP, GIF) into cape textures. Real cape layouts are used as they are; any
 * other picture is stretched onto the cape's outside, mirrored and darkened on the inside, with edges in
 * its border colours and the same picture on the elytra. GIFs keep every frame and its timing.
 * Pure Java (ImageIO), so it is testable without Minecraft.
 */
public final class CapeImages {
    public static final List<String> IMAGE_EXTENSIONS = List.of(".png", ".jpg", ".jpeg", ".gif", ".bmp");
    /** Videos play on the cape like a GIF, decoded small by FFmpeg. */
    public static final List<String> VIDEO_EXTENSIONS = List.of(".mp4", ".webm", ".mov", ".mkv", ".m4v");
    public static final List<String> EXTENSIONS = java.util.stream.Stream.concat(IMAGE_EXTENSIONS.stream(), VIDEO_EXTENSIONS.stream()).toList();
    public static final int MAX_FRAMES = 120, MAX_BYTES = 25 * 1024 * 1024, MAX_SCALE = 410;
    /**
     * A video cape is cropped to the cape's own 10:16 shape and decoded at this size: sharp on the cape, about
     * 15 MB for a full clip in memory, and small enough to upload.
     */
    public static final int VIDEO_WIDTH = 100, VIDEO_HEIGHT = 160, VIDEO_MAX_FPS = 20, VIDEO_MAX_SECONDS = 12;
    public static final long MAX_VIDEO_BYTES = 1024L * 1024 * 1024;

    /** ARGB frames of equal size; {@code delays} in milliseconds. {@code gif} means animated frames (a GIF or a video). */
    public record Picture(int width, int height, List<int[]> frames, int[] delays, boolean gif, boolean video) {
        public Picture(int width, int height, List<int[]> frames, int[] delays, boolean gif) {
            this(width, height, frames, delays, gif, false);
        }
    }

    private CapeImages() {}

    public static boolean supported(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    public static boolean video(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return VIDEO_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    /** GIFs and videos: the files the Animate option applies to. */
    public static boolean animated(String fileName) {
        return video(fileName) || fileName.toLowerCase(Locale.ROOT).endsWith(".gif");
    }

    public static Picture read(Path file) throws IOException {
        if (video(file.getFileName().toString())) {
            if (Files.size(file) > MAX_VIDEO_BYTES) throw new IOException("Videos can be at most 1 GB");
            return readVideo(file, dev.felle.visuals.menu.FfmpegInstaller.command());
        }
        if (Files.size(file) > MAX_BYTES) throw new IOException("Images can be at most 25 MB");
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gif")) return readGif(file);
        try (InputStream input = Files.newInputStream(file);
             ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Not an image Java can read");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true);
                checkSize(reader.getWidth(0), reader.getHeight(0), 1);
                BufferedImage image = reader.read(0);
                return new Picture(image.getWidth(), image.getHeight(), List.of(argb(image)), new int[] {100}, false);
            } finally { reader.dispose(); }
        }
    }

    /**
     * The FFmpeg filter that crops a video to the cape's 10:16 shape around its centre, then scales and paces it.
     * Shared with the upload, so a synced cape looks exactly like the local one.
     */
    public static String videoFilter(double fps) {
        return String.format(Locale.ROOT, "crop=w='min(iw,ih*10/16)':h='min(ih,iw*16/10)',fps=%.3f,scale=%d:%d:flags=area",
                fps, VIDEO_WIDTH, VIDEO_HEIGHT);
    }

    /** The first {@link #VIDEO_MAX_SECONDS} seconds of a video as cape frames, at most {@link #VIDEO_MAX_FPS} a second. */
    public static Picture readVideo(Path file, String ffmpeg) throws IOException {
        double fps;
        try {
            fps = Math.min(VIDEO_MAX_FPS, dev.felle.visuals.menu.VideoProbe.of(ffmpeg, file).fps());
        } catch (IOException unknown) {
            fps = VIDEO_MAX_FPS;
        }
        int maxFrames = (int) Math.ceil(fps * VIDEO_MAX_SECONDS);
        Process process = new ProcessBuilder(ffmpeg, "-nostdin", "-v", "error", "-protocol_whitelist", "file",
                "-i", file.toAbsolutePath().toString(), "-t", Integer.toString(VIDEO_MAX_SECONDS),
                "-map", "0:v:0", "-an", "-sn", "-vf", videoFilter(fps), "-frames:v", Integer.toString(maxFrames),
                "-pix_fmt", "rgba", "-c:v", "pam", "-f", "image2pipe", "pipe:1")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        List<int[]> frames = new ArrayList<>();
        try (var input = new java.io.BufferedInputStream(process.getInputStream(), 1 << 16)) {
            byte[] rgba = null;
            while (frames.size() < maxFrames) {
                int[] size;
                try {
                    size = dev.felle.visuals.menu.PamFrames.readHeader(input, 4096);
                } catch (java.io.EOFException end) {
                    break;
                }
                int pixels = size[0] * size[1];
                if (size[0] != VIDEO_WIDTH || size[1] != VIDEO_HEIGHT) throw new IOException("Unexpected video frame size");
                if (rgba == null) rgba = new byte[pixels * 4];
                if (input.readNBytes(rgba, 0, rgba.length) != rgba.length) break;
                int[] argb = new int[pixels];
                for (int i = 0, o = 0; i < pixels; i++, o += 4)
                    argb[i] = (rgba[o + 3] & 0xFF) << 24 | (rgba[o] & 0xFF) << 16 | (rgba[o + 1] & 0xFF) << 8 | rgba[o + 2] & 0xFF;
                frames.add(argb);
            }
        } finally {
            process.destroyForcibly();
        }
        if (frames.isEmpty()) throw new IOException("FFmpeg could not read this video");
        int[] delays = new int[frames.size()];
        java.util.Arrays.fill(delays, (int) Math.max(20, Math.round(1000 / fps)));
        return new Picture(VIDEO_WIDTH, VIDEO_HEIGHT, frames, delays, true, true);
    }

    /** Synced video capes are at most this large after {@link #compactVideo}; the server refuses larger files. */
    public static final int MAX_SYNCED_VIDEO_BYTES = 3 * 1024 * 1024;

    /**
     * Writes the small copy of a video cape that is shared with other players: cropped and scaled exactly as it
     * is shown, silent, at most 12 seconds, as H.264 MP4. A typical clip is a few hundred kilobytes instead of
     * megabytes. Falls back to MPEG-4 Part 2 when the FFmpeg build has no H.264 encoder.
     */
    public static void compactVideo(Path source, Path target, String ffmpeg) throws IOException {
        double fps;
        try {
            fps = Math.min(VIDEO_MAX_FPS, dev.felle.visuals.menu.VideoProbe.of(ffmpeg, source).fps());
        } catch (IOException unknown) {
            fps = VIDEO_MAX_FPS;
        }
        List<List<String>> encoders = List.of(
                List.of("-c:v", "libx264", "-preset", "slow", "-crf", "27", "-pix_fmt", "yuv420p", "-profile:v", "main"),
                List.of("-c:v", "mpeg4", "-q:v", "7", "-pix_fmt", "yuv420p"));
        IOException last = null;
        for (List<String> encoder : encoders) {
            List<String> command = new ArrayList<>(List.of(ffmpeg, "-nostdin", "-v", "error", "-y",
                    "-protocol_whitelist", "file", "-i", source.toAbsolutePath().toString(),
                    "-t", Integer.toString(VIDEO_MAX_SECONDS), "-map", "0:v:0", "-an", "-sn", "-dn",
                    "-map_metadata", "-1", "-vf", videoFilter(fps)));
            command.addAll(encoder);
            command.addAll(List.of("-movflags", "+faststart", "-f", "mp4", target.toAbsolutePath().toString()));
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (!process.waitFor(120, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Making the small copy took too long");
                if (process.exitValue() == 0 && Files.isRegularFile(target) && Files.size(target) > 0) {
                    if (Files.size(target) > MAX_SYNCED_VIDEO_BYTES) throw new IOException("The video is still over 3 MB after shrinking");
                    return;
                }
                last = new IOException("FFmpeg could not shrink the video");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while shrinking the video");
            } finally {
                process.destroyForcibly();
            }
        }
        throw last;
    }

    private static Picture readGif(Path file) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        if (!readers.hasNext()) throw new IOException("No GIF reader");
        ImageReader reader = readers.next();
        try (InputStream input = Files.newInputStream(file);
             ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            reader.setInput(stream, false);
            int width = -1, height = -1;
            Node screen = child(reader.getStreamMetadata() == null ? null : reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
            if (screen != null) { width = attr(screen, "logicalScreenWidth", -1); height = attr(screen, "logicalScreenHeight", -1); }
            List<int[]> frames = new ArrayList<>();
            List<Integer> delays = new ArrayList<>();
            BufferedImage canvas = null;
            for (int index = 0; index < MAX_FRAMES; index++) {
                BufferedImage frame;
                try {
                    int fw = reader.getWidth(index), fh = reader.getHeight(index);
                    checkSize(fw, fh, 1);
                    checkSize(width > 0 ? width : fw, height > 0 ? height : fh, index + 1);
                    frame = reader.read(index);
                } catch (IndexOutOfBoundsException end) { break; }
                IIOMetadata meta = reader.getImageMetadata(index);
                Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
                Node descriptor = child(root, "ImageDescriptor"), control = child(root, "GraphicControlExtension");
                int left = attr(descriptor, "imageLeftPosition", 0), top = attr(descriptor, "imageTopPosition", 0);
                if (canvas == null) {
                    if (width <= 0) width = frame.getWidth() + left;
                    if (height <= 0) height = frame.getHeight() + top;
                    checkSize(width, height, index + 1);
                    canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                }
                String disposal = control == null ? "none" : control.getAttributes().getNamedItem("disposalMethod").getNodeValue();
                BufferedImage previous = disposal.equals("restoreToPrevious") ? copy(canvas) : null;
                Graphics2D g = canvas.createGraphics();
                g.drawImage(frame, left, top, null);
                g.dispose();
                frames.add(argb(canvas));
                // Browsers treat tiny delays as 100 ms; so do we.
                int delay = control == null ? 10 : attr(control, "delayTime", 10);
                delays.add(delay <= 1 ? 100 : delay * 10);
                if (disposal.equals("restoreToBackgroundColor")) {
                    Graphics2D clear = canvas.createGraphics();
                    clear.setComposite(java.awt.AlphaComposite.Clear);
                    clear.fillRect(left, top, frame.getWidth(), frame.getHeight());
                    clear.dispose();
                } else if (previous != null) canvas = previous;
            }
            if (frames.isEmpty()) throw new IOException("The GIF has no frames");
            return new Picture(width, height, frames, delays.stream().mapToInt(Integer::intValue).toArray(), true);
        } finally { reader.dispose(); }
    }

    private static void checkSize(int width, int height, int frames) throws IOException {
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096 || (long) width * height * frames > 100_000_000L)
            throw new IOException("Image or animation is too large");
    }

    /** Scale (1..16) of the 64x32 cape canvas so the outside panel roughly matches the picture's detail. */
    public static int scaleFor(int width, int height, int frames) {
        int k = (int) Math.ceil(Math.max(height / 16.0, width / 10.0));
        k = Math.clamp(k, 1, MAX_SCALE);
        return k;
    }

    /** Bound the repeatedly uploaded animation atlas to 2048x1024; still artwork keeps full resolution. */
    public static int animatedScaleFor(int width, int height) {
        return Math.min(32, scaleFor(width, height, 1));
    }

    /** Effective picture dimensions; 0 is 32x16, 1 retains every source pixel. */
    public static int[] pixelatedDimensions(int width, int height, float amount) {
        float t = Math.clamp(amount, 0f, 1f);
        if (!Float.isFinite(t)) t = 1f;
        return new int[] { Math.max(1, Math.round(Math.min(width, 32) + (width - Math.min(width, 32)) * t)),
                Math.max(1, Math.round(Math.min(height, 16) + (height - Math.min(height, 16)) * t)) };
    }

    /** Downsample to the chosen resolution; original means the original source array. */
    public static int[] pixelate(int[] source, int width, int height, float amount) {
        int[] size = pixelatedDimensions(width, height, amount);
        int dw = size[0], dh = size[1];
        if (dw == width && dh == height) return source;
        int[] result = new int[dw * dh];
        for (int y = 0; y < dh; y++) for (int x = 0; x < dw; x++)
            result[y * dw + x] = source[Math.min(height - 1, y * height / dh) * width + Math.min(width - 1, x * width / dw)];
        return result;
    }

    /**
     * Lays a picture onto a 64x32 cape canvas at scale {@code k}: outside (1..11 x 1..17) stretched,
     * inside (12..22 x 1..17) mirrored and darker, edges from the border, and the elytra panels.
     */
    public static int[] toCape(int[] src, int w, int h, int k) { return toCape(src, w, h, k, false); }

    public static int[] toCape(int[] src, int w, int h, int k, boolean pixelated) {
        int cw = 64 * k, ch = 32 * k;
        int[] out = new int[cw * ch];
        int edge = shade(average(src, w, h), 0.8f);
        fill(out, cw, 0, k, 22 * k, 17 * k, edge);
        blit(out, cw, src, w, h, 1 * k, 1 * k, 10 * k, 16 * k, false, 1f, pixelated);
        blit(out, cw, src, w, h, 12 * k, 1 * k, 10 * k, 16 * k, true, 0.62f, pixelated);
        fill(out, cw, 1 * k, 0, 10 * k, k, edge);   // top
        fill(out, cw, 11 * k, 0, 10 * k, k, edge);  // bottom
        elytra(out, cw, src, w, h, k, edge, pixelated);
        return out;
    }

    /**
     * Minecraft's own elytra texture is mostly transparent: only a wing-shaped part of the outer face and a few edge
     * pixels are drawn, and the model renders without back-face culling, so the wing reads as one thin shaped sheet.
     * These rows are that shape over the elytra area (x 22..45, y 0..21 of the 64x32 layout). Filling the whole area
     * instead turned the elytra into a thick rectangular slab.
     */
    private static final String[] ELYTRA_SHAPE = {
            ".........#########......",
            "..........##............",
            "............########....",
            "............#########...",
            ".............#########..",
            ".............#########..",
            ".............#########..",
            ".............##########.",
            ".............##########.",
            ".............##########.",
            ".............##########.",
            "#.............##########",
            "#.............##########",
            "#.............##########",
            "#.............##########",
            "#.............##########",
            "#..............#########",
            "#..............#########",
            "#..............#########",
            "#...............########",
            "#...............########",
            "#................#######"};
    public static final int ELYTRA_X = 22, ELYTRA_WIDTH = 24, ELYTRA_HEIGHT = 22;

    /** Whether the 64x32-layout pixel (x, y) is part of the vanilla wing shape. */
    public static boolean elytraPixel(int x, int y) {
        int column = x - ELYTRA_X;
        return y >= 0 && y < ELYTRA_HEIGHT && column >= 0 && column < ELYTRA_WIDTH && ELYTRA_SHAPE[y].charAt(column) == '#';
    }

    /**
     * The elytra: the whole picture goes on the outer face, cropped to the panel's shape rather than squeezed, the
     * rim in the border colour, and everything outside the vanilla wing shape left clear, so it is as thin as
     * Minecraft's own.
     */
    private static void elytra(int[] out, int cw, int[] src, int w, int h, int k, int edge, boolean pixelated) {
        // Taller panels than the picture: trim the sides; wider ones: trim the top and bottom.
        int cropW = Math.min(w, Math.max(1, h / 2)), cropH = Math.min(h, cropW * 2);
        int startX = (w - cropW) / 2, startY = (h - cropH) / 2;
        int[] crop = new int[cropW * cropH];
        for (int y = 0; y < cropH; y++) System.arraycopy(src, (startY + y) * w + startX, crop, y * cropW, cropW);
        fill(out, cw, ELYTRA_X * k, 0, ELYTRA_WIDTH * k, ELYTRA_HEIGHT * k, edge);
        blit(out, cw, crop, cropW, cropH, 36 * k, 2 * k, 10 * k, 20 * k, false, 1f, pixelated); // outer face
        maskElytra(out, cw, k);
    }

    /** Clears every pixel of the elytra area outside the vanilla wing shape; {@code k} canvas pixels per layout pixel. */
    public static void maskElytra(int[] argb, int cw, int k) {
        for (int y = 0; y < ELYTRA_HEIGHT * k; y++)
            for (int x = ELYTRA_X * k; x < (ELYTRA_X + ELYTRA_WIDTH) * k; x++)
                if (!elytraPixel(x / k, y / k)) argb[y * cw + x] = 0;
    }

    /**
     * Real cape files are used as drawn, with two repairs for the elytra: an area painted solid edge to edge gets
     * the vanilla wing shape (else it is a thick slab), and an empty one (classic 22x17 capes have none, so the
     * elytra was invisible) gets the cape's outside face, like a picture cape.
     */
    public static void repairElytra(int[] argb, int cw) {
        int k = cw / 64, ch = argb.length / Math.max(1, cw);
        if (k < 1 || ch < ELYTRA_HEIGHT * k) return;
        boolean solid = true, empty = true;
        for (int y = 0; y < ELYTRA_HEIGHT * k; y++)
            for (int x = ELYTRA_X * k; x < (ELYTRA_X + ELYTRA_WIDTH) * k; x++) {
                if ((argb[y * cw + x] >>> 24) == 0) solid = false;
                else empty = false;
            }
        if (solid) maskElytra(argb, cw, k);
        else if (empty) {
            int w = 10 * k, h = 16 * k;
            int[] face = new int[w * h];
            for (int y = 0; y < h; y++) System.arraycopy(argb, (k + y) * cw + k, face, y * w, w);
            for (int i = 0; i < face.length; i++) face[i] |= 0xFF000000;
            elytra(argb, cw, face, w, h, k, shade(average(face, w, h), 0.8f), true);
        }
    }

    private static void blit(int[] out, int cw, int[] src, int w, int h, int x0, int y0, int bw, int bh, boolean mirror, float light, boolean pixelated) {
        if (pixelated) {
            int[] xmap = new int[bw];
            for (int x = 0; x < bw; x++) {
                int sx = (int) ((long) x * w / bw);
                xmap[x] = mirror ? w - 1 - sx : sx;
            }
            for (int y = 0; y < bh; y++) {
                int sourceRow = (int) ((long) y * h / bh) * w, targetRow = (y0 + y) * cw + x0;
                for (int x = 0; x < bw; x++) out[targetRow + x] = shade(src[sourceRow + xmap[x]] | 0xFF000000, light);
            }
            return;
        }
        for (int y = 0; y < bh; y++)
            for (int x = 0; x < bw; x++) {
                float u = (x + 0.5f) / bw * w - 0.5f, v = (y + 0.5f) / bh * h - 0.5f;
                if (mirror) u = w - 1 - u;
                out[(y0 + y) * cw + x0 + x] = shade((pixelated ? src[Math.clamp(Math.round(v), 0, h - 1) * w + Math.clamp(Math.round(u), 0, w - 1)] : bilinear(src, w, h, u, v)) | 0xFF000000, light);
            }
    }

    private static void fill(int[] out, int cw, int x0, int y0, int bw, int bh, int color) {
        for (int y = y0; y < y0 + bh; y++) for (int x = x0; x < x0 + bw; x++) out[y * cw + x] = color;
    }

    private static int bilinear(int[] src, int w, int h, float u, float v) {
        int x0 = Math.clamp((int) Math.floor(u), 0, w - 1), y0 = Math.clamp((int) Math.floor(v), 0, h - 1);
        int x1 = Math.min(x0 + 1, w - 1), y1 = Math.min(y0 + 1, h - 1);
        float fx = Math.clamp(u - x0, 0f, 1f), fy = Math.clamp(v - y0, 0f, 1f);
        int a = src[y0 * w + x0], b = src[y0 * w + x1], c = src[y1 * w + x0], d = src[y1 * w + x1];
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            float top = ((a >>> shift) & 255) * (1 - fx) + ((b >>> shift) & 255) * fx;
            float bottom = ((c >>> shift) & 255) * (1 - fx) + ((d >>> shift) & 255) * fx;
            result |= Math.round(top * (1 - fy) + bottom * fy) << shift;
        }
        return result;
    }

    private static int average(int[] src, int w, int h) {
        long r = 0, g = 0, b = 0, n = 0;
        for (int x = 0; x < w; x++) for (int y : new int[] {0, h - 1}) { int p = src[y * w + x]; r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++; }
        for (int y = 0; y < h; y++) for (int x : new int[] {0, w - 1}) { int p = src[y * w + x]; r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++; }
        return 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    private static int shade(int argb, float light) {
        if (light == 1f) return argb;
        int r = Math.round(((argb >> 16) & 255) * light), g = Math.round(((argb >> 8) & 255) * light), b = Math.round((argb & 255) * light);
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    private static int[] argb(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static BufferedImage copy(BufferedImage image) {
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return copy;
    }

    private static Node child(Node node, String name) {
        if (node == null) return null;
        for (Node c = node.getFirstChild(); c != null; c = c.getNextSibling()) if (c.getNodeName().equals(name)) return c;
        return null;
    }

    private static int attr(Node node, String name, int fallback) {
        if (node == null) return fallback;
        NamedNodeMap attributes = node.getAttributes();
        Node item = attributes == null ? null : attributes.getNamedItem(name);
        try { return item == null ? fallback : Integer.parseInt(item.getNodeValue()); }
        catch (NumberFormatException e) { return fallback; }
    }
}
