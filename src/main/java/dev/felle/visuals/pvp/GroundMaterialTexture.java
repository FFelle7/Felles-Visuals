package dev.felle.visuals.pvp;

import dev.felle.visuals.SkySettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Settings texels shared by all ground materials. (0,0) tint RGB with strength in alpha; (1,0).r reflection strength;
 * (2,0) and (3,0) the player's feet relative to the camera, for materials centred on the player (Golden rings):
 * each axis x, y, z is a 16-bit value, high byte in texel 2 and low byte in texel 3, mapping -64..64 blocks.
 * The settings upload only when they change; the position only while such a material is shown.
 */
final class GroundMaterialTexture {
    static final Identifier ID = Identifier.fromNamespaceAndPath("fellesvisuals", "ground_material");
    /** Half the range the feet offset can encode, in blocks. */
    static final float FEET_RANGE = 64f;
    private static DynamicTexture texture;
    private static int previousTint, previousReflection, previousHigh, previousLow;

    static void update(SkySettings settings, double feetX, double feetY, double feetZ) {
        int tint = Math.round(settings.arenaTintStrength * 255) << 24 | settings.arenaTint;
        int reflection = 0xFF000000 | Math.round(settings.arenaReflectionStrength * 255) << 16;
        int high = previousHigh, low = previousLow;
        if (settings.arenaStyle == ArenaStyle.GOLDEN_RINGS) {
            int x = encode(feetX), y = encode(feetY), z = encode(feetZ);
            // setPixel takes ARGB: x in red, y in green, z in blue.
            high = 0xFF000000 | (x >>> 8) << 16 | (y >>> 8) << 8 | (z >>> 8);
            low = 0xFF000000 | (x & 255) << 16 | (y & 255) << 8 | (z & 255);
        }
        if (texture == null) {
            texture = new DynamicTexture(() -> "FellesVisuals ground material", 4, 1, true);
            Minecraft.getInstance().getTextureManager().register(ID, texture);
        } else if (tint == previousTint && reflection == previousReflection && high == previousHigh && low == previousLow) return;
        texture.getPixels().setPixel(0, 0, tint);
        texture.getPixels().setPixel(1, 0, reflection);
        texture.getPixels().setPixel(2, 0, high);
        texture.getPixels().setPixel(3, 0, low);
        texture.upload();
        previousTint = tint; previousReflection = reflection; previousHigh = high; previousLow = low;
    }

    /** -FEET_RANGE..FEET_RANGE blocks to 0..65535. */
    static int encode(double blocks) {
        double unit = (Math.clamp(blocks, -FEET_RANGE, FEET_RANGE) + FEET_RANGE) / (2 * FEET_RANGE);
        return (int) Math.round(unit * 65535);
    }
}
