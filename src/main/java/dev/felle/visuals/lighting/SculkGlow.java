package dev.felle.visuals.lighting;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The glowing layer of the sculk blocks, made from the sculk textures the player has installed each time the block
 * atlas loads. Resource packs keep their own look, resolution and animation, and no Minecraft artwork is shipped.
 */
public record SculkGlow() implements SpriteSource {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("fellesvisuals", "sculk_glow");
    public static final MapCodec<SculkGlow> CODEC = MapCodec.unit(new SculkGlow());
    static final List<String> TEXTURES = List.of("calibrated_sculk_sensor_input_side", "calibrated_sculk_sensor_top",
            "sculk", "sculk_catalyst_bottom", "sculk_catalyst_side", "sculk_catalyst_side_bloom", "sculk_catalyst_top",
            "sculk_catalyst_top_bloom", "sculk_sensor_bottom", "sculk_sensor_side", "sculk_sensor_tendril_active",
            "sculk_sensor_tendril_inactive", "sculk_sensor_top", "sculk_shrieker_bottom",
            "sculk_shrieker_can_summon_inner_top", "sculk_shrieker_inner_top", "sculk_shrieker_side", "sculk_vein");

    /** Keeps the cyan specks, lifts the bright ones by 12% and clears everything else. */
    static int glow(int argb) {
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        int high = Math.max(g, b), range = high - r;
        if (argb >>> 24 == 0 || r >= Math.min(g, b) || high < 36 || range * 2 < high || Math.abs(g - b) * 3 > range) return 0;
        if (high <= 112) return argb;
        return argb & 0xFF000000 | Math.min(255, r * 28 / 25) << 16 | Math.min(255, g * 28 / 25) << 8 | Math.min(255, b * 28 / 25);
    }

    @Override
    public void run(ResourceManager resources, Output output) {
        for (String name : TEXTURES) {
            Identifier glow = Identifier.fromNamespaceAndPath("fellesvisuals", "block/glow/" + name);
            // A pack may still bring its own glowing layer.
            if (resources.getResource(TEXTURE_ID_CONVERTER.idToFile(glow)).isPresent()) continue;
            var base = resources.getResource(TEXTURE_ID_CONVERTER.idToFile(Identifier.withDefaultNamespace("block/" + name)));
            output.add(glow, loader -> {
                SpriteContents made = base.isEmpty() ? null : loader.loadSprite(glow, masked(base.get()));
                // An unreadable texture means no glow, never the purple missing texture on top of the block.
                return made != null ? made : new SpriteContents(glow, new FrameSize(16, 16), new NativeImage(16, 16, true));
            });
        }
    }

    private static Resource masked(Resource base) {
        return new Resource(base.source(), () -> {
            try (InputStream in = base.open(); NativeImage image = NativeImage.read(in)) {
                int w = image.getWidth(), h = image.getHeight();
                BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, glow(image.getPixel(x, y)));
                var bytes = new ByteArrayOutputStream();
                if (!ImageIO.write(out, "png", bytes)) throw new IOException("No PNG writer");
                return new ByteArrayInputStream(bytes.toByteArray());
            }
        }, base::metadata);
    }

    @Override
    public MapCodec<SculkGlow> codec() { return CODEC; }
}
