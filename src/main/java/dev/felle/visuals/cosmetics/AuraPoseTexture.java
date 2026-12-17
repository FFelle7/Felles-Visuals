package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Where each body part is, for the aura shader. One row per aura drawn: the inverse draw basis, which parts are
 * shown, the inverse of every part's pose, then the worn cosmetics' {@link AuraSilhouette} quads. Values are 16-bit
 * fixed point, two to a texel. Layout read by aura.fsh.
 */
final class AuraPoseTexture {
    static final Identifier ID = Identifier.fromNamespaceAndPath("fellesvisuals", "aura_poses");
    private static final int HEADER_TEXELS = 7, TEXELS_PER_PART = 6, PARTS = 6;
    /** The quad count, then per quad: bounding sphere (2 texels), four corners (6) and thickness (1). */
    private static final int QUAD_BASE = HEADER_TEXELS + PARTS * TEXELS_PER_PART, TEXELS_PER_QUAD = 9;
    private static final int GROUP = 8, GROUP_BASE = QUAD_BASE + 1 + AuraSilhouette.MAX * TEXELS_PER_QUAD;
    private static final int WIDTH = GROUP_BASE + 3 * ((AuraSilhouette.MAX + GROUP - 1) / GROUP), ROWS = 32;
    /** Mirrored by aura.fsh. */
    private static final float AXIS_RANGE = 2f, OFFSET_RANGE = 8f;

    private static DynamicTexture texture;
    /** One row, so a draw uploads only its own data. */
    private static NativeImage staging;
    private static int nextRow;

    private AuraPoseTexture() {}

    static void prepare() {
        if (texture != null) return;
        texture = new DynamicTexture(() -> "FellesVisuals aura poses", WIDTH, ROWS, true);
        staging = new NativeImage(WIDTH, 1, true);
        Minecraft.getInstance().getTextureManager().register(ID, texture);
    }

    /** The world and each preview keep independent pose rows until their geometry is consumed. */
    static int write(Matrix4f pose, int visibleParts, boolean slim, Matrix4f[] inverseParts, AuraSilhouette cosmetics) {
        prepare();
        NativeImage image = staging;
        int row = nextRow;
        nextRow = (nextRow + 1) % ROWS;
        image.setPixel(0, 0, texel(0, visibleParts | (slim ? 1 << 7 : 0)));
        // A direction only needs relative axis scales. Normalising avoids fixed-point clipping in scaled GUI previews.
        var basis = new org.joml.Matrix3f(pose).invert();
        Vector3f basisRow = new Vector3f();
        float longest = Math.max(basis.getColumn(0, basisRow).length(),
            Math.max(basis.getColumn(1, basisRow).length(), basis.getColumn(2, basisRow).length()));
        basis.scale(1f / longest);
        for (int i = 0; i < 3; i++) {
            basis.getRow(i, basisRow);
            image.setPixel(1 + 2 * i, 0, texel(fixed(basisRow.x, AXIS_RANGE), fixed(basisRow.y, AXIS_RANGE)));
            image.setPixel(2 + 2 * i, 0, texel(fixed(basisRow.z, AXIS_RANGE), 0));
        }
        Vector4f line = new Vector4f();
        for (int part = 0; part < PARTS; part++) {
            for (int axis = 0; axis < 3; axis++) {
                inverseParts[part].getRow(axis, line);
                int x = HEADER_TEXELS + part * TEXELS_PER_PART + axis * 2;
                image.setPixel(x, 0, texel(fixed(line.x, AXIS_RANGE), fixed(line.y, AXIS_RANGE)));
                image.setPixel(x + 1, 0, texel(fixed(line.z, AXIS_RANGE), fixed(line.w, OFFSET_RANGE)));
            }
        }
        // Adjacent faces usually share a wing or hat. Bound eight at once for ray rejection.
        for (int first = 0; first < cosmetics.count(); first += GROUP) {
            for (int axis = 0; axis < 3; axis++) {
                float lo = OFFSET_RANGE, hi = -OFFSET_RANGE;
                for (int q = first; q < Math.min(first + GROUP, cosmetics.count()); q++) {
                    float padding = cosmetics.thickness(q) + 0.001f;
                    for (int corner = 0; corner < 4; corner++) {
                        float at = cosmetics.corner(q, corner, axis);
                        lo = Math.min(lo, at - padding);
                        hi = Math.max(hi, at + padding);
                    }
                }
                image.setPixel(GROUP_BASE + first / GROUP * 3 + axis, 0, texel(fixed(lo, OFFSET_RANGE), fixed(hi, OFFSET_RANGE)));
            }
        }
        image.setPixel(QUAD_BASE, 0, texel(cosmetics.count(), 0));
        for (int quad = 0; quad < cosmetics.count(); quad++) writeQuad(image, quad, cosmetics);
        com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder()
            .writeToTexture(texture.getTexture(), image, 0, 0, 0, row);
        return row;
    }

    private static void writeQuad(NativeImage image, int quad, AuraSilhouette cosmetics) {
        float cx = 0, cy = 0, cz = 0;
        for (int corner = 0; corner < 4; corner++) {
            cx += cosmetics.corner(quad, corner, 0) * 0.25f;
            cy += cosmetics.corner(quad, corner, 1) * 0.25f;
            cz += cosmetics.corner(quad, corner, 2) * 0.25f;
        }
        float reach = 0;
        for (int corner = 0; corner < 4; corner++) {
            float dx = cosmetics.corner(quad, corner, 0) - cx, dy = cosmetics.corner(quad, corner, 1) - cy, dz = cosmetics.corner(quad, corner, 2) - cz;
            reach = Math.max(reach, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        int x = QUAD_BASE + 1 + quad * TEXELS_PER_QUAD;
        image.setPixel(x, 0, texel(fixed(cx, OFFSET_RANGE), fixed(cy, OFFSET_RANGE)));
        image.setPixel(x + 1, 0, texel(fixed(cz, OFFSET_RANGE), fixed(reach + cosmetics.thickness(quad), OFFSET_RANGE)));
        for (int pair = 0; pair < 6; pair++) {
            int first = pair * 2, second = first + 1;
            image.setPixel(x + 2 + pair, 0, texel(fixed(cosmetics.corner(quad, first / 3, first % 3), OFFSET_RANGE),
                fixed(cosmetics.corner(quad, second / 3, second % 3), OFFSET_RANGE)));
        }
        image.setPixel(x + 8, 0, texel(fixed(cosmetics.thickness(quad), OFFSET_RANGE), 0));
    }

    private static int fixed(float value, float range) {
        return Math.clamp(Math.round((value / range * 0.5f + 0.5f) * 65535f), 0, 65535);
    }

    /** Red and green hold the first value, blue and alpha the second. */
    private static int texel(int first, int second) {
        return (second & 255) << 24 | (first >>> 8) << 16 | (first & 255) << 8 | (second >>> 8);
    }
}
