package dev.felle.visuals.music.render;

import com.mojang.blaze3d.platform.NativeImage;
import dev.felle.visuals.music.MusicVisualizerManager;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Uploads the current track's album art. JPEG and PNG are decoded with LWJGL's STB (vanilla's
 * {@code NativeImage.read} only accepts PNG) and box-downscaled to at most 128 px. One texture is
 * kept and replaced per track; render thread only.
 */
public final class AlbumArtTexture {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    public static final Identifier ID = Identifier.fromNamespaceAndPath("fellesvisuals", "music/album_art");
    private static final int MAX_SIZE = 128;
    private static final int MAX_ENCODED_BYTES = 4 * 1024 * 1024;
    private static final int MAX_SOURCE_SIZE = 4096;
    private static final long MAX_SOURCE_PIXELS = 4L * 1024 * 1024;

    private MusicVisualizerManager.Artwork shown;
    private boolean available;
    private int width, height;

    /** Returns true when a texture for {@code artwork} is ready to draw. */
    public boolean update(MusicVisualizerManager.Artwork artwork) {
        if (artwork == shown) return available;
        shown = artwork;
        available = false;
        if (artwork == null || artwork.bytes() == null) return false;
        NativeImage image = decode(artwork.bytes());
        if (image == null) return false;
        width = image.getWidth();
        height = image.getHeight();
        Minecraft.getInstance().getTextureManager().register(ID, new DynamicTexture(() -> "FellesVisuals album art", image));
        available = true;
        return true;
    }

    public int width() { return width; }
    public int height() { return height; }

    private static NativeImage decode(byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_ENCODED_BYTES) return null;
        ByteBuffer encoded = MemoryUtil.memAlloc(bytes.length);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoded.put(bytes).flip();
            IntBuffer w = stack.mallocInt(1), h = stack.mallocInt(1), components = stack.mallocInt(1);
            if (!STBImage.stbi_info_from_memory(encoded, w, h, components)
                    || !acceptableDimensions(w.get(0), h.get(0))) return null;
            ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, w, h, components, 4);
            if (pixels == null) {
                LOGGER.fine("Album art could not be decoded: " + STBImage.stbi_failure_reason());
                return null;
            }
            try {
                int sourceWidth = w.get(0), sourceHeight = h.get(0);
                if (!acceptableDimensions(sourceWidth, sourceHeight)) return null;
                int step = Math.max(1, (int) Math.ceil(Math.max(sourceWidth, sourceHeight) / (double) MAX_SIZE));
                int targetWidth = (sourceWidth + step - 1) / step, targetHeight = (sourceHeight + step - 1) / step;
                NativeImage image = new NativeImage(targetWidth, targetHeight, false);
                boolean complete = false;
                try {
                    for (int y = 0; y < targetHeight; y++) {
                        for (int x = 0; x < targetWidth; x++) {
                            int r = 0, g = 0, b = 0, a = 0, n = 0;
                            for (int dy = 0; dy < Math.min(step, sourceHeight - y * step); dy++) {
                                for (int dx = 0; dx < Math.min(step, sourceWidth - x * step); dx++) {
                                    int index = ((y * step + dy) * sourceWidth + (x * step + dx)) * 4;
                                    r += pixels.get(index) & 255;
                                    g += pixels.get(index + 1) & 255;
                                    b += pixels.get(index + 2) & 255;
                                    a += pixels.get(index + 3) & 255;
                                    n++;
                                }
                            }
                            image.setPixel(x, y, (a / n) << 24 | (r / n) << 16 | (g / n) << 8 | (b / n));
                        }
                    }
                    complete = true;
                    return image;
                } finally {
                    if (!complete) image.close();
                }
            } finally {
                STBImage.stbi_image_free(pixels);
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.log(Level.FINE, "Album art could not be decoded", error);
            return null;
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    private static boolean acceptableDimensions(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_SOURCE_SIZE && height <= MAX_SOURCE_SIZE
                && (long) width * height <= MAX_SOURCE_PIXELS;
    }
}
