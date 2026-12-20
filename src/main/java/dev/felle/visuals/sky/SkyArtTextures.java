package dev.felle.visuals.sky;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.felle.visuals.SkyArt;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Render-thread cache. Keep a world sky and a preview, never a texture per visited swatch. */
final class SkyArtTextures {
    private static final LinkedHashMap<String, SkyArtTextures> RESIDENT = new LinkedHashMap<>(4, .75f, true);
    private static final Set<String> FAILED = new HashSet<>();
    private static final int LEVELS = 5;
    private final GpuTexture texture;
    private final GpuTextureView view;

    static GpuTextureView view(SkyArt art) {
        if (art == null || FAILED.contains(art.path)) return null;
        var cached = RESIDENT.get(art.path);
        if (cached != null) return cached.view;
        try (NativeImage image = decode(art)) {
            var loaded = new SkyArtTextures(image);
            RESIDENT.put(art.path, loaded);
            if (RESIDENT.size() > 2) RESIDENT.pollFirstEntry().getValue().close();
            return loaded.view;
        } catch (IOException | RuntimeException error) {
            FAILED.add(art.path);
            LoggerFactory.getLogger("FellesVisuals").warn("Using the procedural sky for {}", art.path, error);
            return null;
        }
    }

    private static NativeImage decode(SkyArt art) throws IOException {
        var id = Identifier.fromNamespaceAndPath("fellesvisuals", art.path);
        try (var stream = Minecraft.getInstance().getResourceManager().open(id);
             var stack = MemoryStack.stackPush()) {
            byte[] jpg = stream.readAllBytes();
            var input = MemoryUtil.memAlloc(jpg.length);
            try {
                input.put(jpg).flip();
                var w = stack.mallocInt(1);
                var h = stack.mallocInt(1);
                var channels = stack.mallocInt(1);
                if (!STBImage.stbi_info_from_memory(input, w, h, channels)
                        || w.get(0) != 2720 || h.get(0) != 816)
                    throw new IOException("Expected a 2720 by 816 sky texture");
                var pixels = STBImage.stbi_load_from_memory(input, w, h, channels, 4);
                if (pixels == null) throw new IOException(STBImage.stbi_failure_reason());
                // NativeImage owns the STB allocation until upload, including exceptional exits.
                return new NativeImage(NativeImage.Format.RGBA, w.get(0), h.get(0), true, MemoryUtil.memAddress(pixels));
            } finally { MemoryUtil.memFree(input); }
        }
    }

    private SkyArtTextures(NativeImage image) {
        var device = RenderSystem.getDevice();
        int w = image.getWidth(), h = image.getHeight();
        texture = device.createTexture("FellesVisuals sky artwork", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                GpuFormat.RGBA8_UNORM, w, h, 1, LEVELS);
        try {
            var encoder = device.createCommandEncoder();
            encoder.writeToTexture(texture, image, 0, 0, 0, 0);
            // Filter thin rings and stars when seen obliquely, in the thumbnails and on the 0x tier.
            NativeImage previous = image;
            try {
                for (int level = 1; level < LEVELS; level++) {
                    var next = new NativeImage(w >> level, h >> level, false);
                    try {
                        previous.resizeSubRectTo(0, 0, previous.getWidth(), previous.getHeight(), next);
                    } finally {
                        if (previous != image) previous.close();
                        previous = next;
                    }
                    encoder.writeToTexture(texture, next, level, 0, 0, 0);
                }
            } finally {
                if (previous != image) previous.close();
            }
            view = device.createTextureView(texture);
        } catch (RuntimeException error) {
            texture.close();
            throw error;
        }
    }

    private void close() {
        view.close();
        texture.close();
    }

    static void reset() {
        RESIDENT.values().forEach(SkyArtTextures::close);
        RESIDENT.clear();
        FAILED.clear();
    }
}
