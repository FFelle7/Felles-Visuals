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
    public static final List<String> EXTENSIONS = List.of(".png", ".jpg", ".jpeg", ".gif", ".bmp");
    public static final int MAX_FRAMES = 120, MAX_BYTES = 25 * 1024 * 1024, MAX_SCALE = 410;

    /** ARGB frames of equal size; {@code delays} in milliseconds. */
    public record Picture(int width, int height, List<int[]> frames, int[] delays, boolean gif) {}

    private CapeImages() {}

    public static boolean supported(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    public static Picture read(Path file) throws IOException {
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
     * The vanilla elytra layout: each wing is a 10x20 panel with a 2-thick rim. The whole picture goes on each panel,
     * cropped to the panel's shape rather than squeezed, so it keeps its proportions on the wing.
     */
    private static void elytra(int[] out, int cw, int[] src, int w, int h, int k, int edge, boolean pixelated) {
        // Taller panels than the picture: trim the sides; wider ones: trim the top and bottom.
        int cropW = Math.min(w, Math.max(1, h / 2)), cropH = Math.min(h, cropW * 2);
        int startX = (w - cropW) / 2, startY = (h - cropH) / 2;
        int[] crop = new int[cropW * cropH];
        for (int y = 0; y < cropH; y++) System.arraycopy(src, (startY + y) * w + startX, crop, y * cropW, cropW);
        fill(out, cw, 22 * k, 0, 24 * k, 22 * k, edge);
        blit(out, cw, crop, cropW, cropH, 24 * k, 2 * k, 10 * k, 20 * k, true, 0.62f, pixelated); // underside
        blit(out, cw, crop, cropW, cropH, 36 * k, 2 * k, 10 * k, 20 * k, false, 1f, pixelated);   // outer face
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
