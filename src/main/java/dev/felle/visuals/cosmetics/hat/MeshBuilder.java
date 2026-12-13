package dev.felle.visuals.cosmetics.hat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Collects an imported model's triangles in its own units and axes, then bakes them into a {@link HatMesh}:
 * every texture stacked into one atlas, the axes turned into hat space and the size fitted to a head.
 */
final class MeshBuilder {
    static final int MAX_VERTICES = 240_000, MAX_ATLAS = 4096;
    /** Fitted hats are this wide (blocks): a little wider than the 0.5 block head, like a real hat. */
    static final float FIT_WIDTH = 0.62f;
    /** Which way a format's models face: glTF faces +z, Blockbench and most OBJ exports -z. */
    enum Front { NEG_Z, POS_Z }

    private static final int STRIDE = 8; // x y z u v nx ny nz
    private static final int SOLID = -1;
    private final List<HatFormats.Image> textures = new ArrayList<>();
    private float[] data = new float[STRIDE * 3 * 256];
    private int[] colors = new int[3 * 256], materials = new int[3 * 256];
    private int count;
    private boolean blend;

    /** Adds a texture and returns its material id for {@link #vertex}. */
    int texture(HatFormats.Image image) {
        textures.add(image);
        return textures.size() - 1;
    }

    /** The material id of untextured surfaces: they show their vertex colour. */
    int solid() { return SOLID; }

    /** The model asks for alpha blending (glTF BLEND, OBJ dissolve): partly see-through pixels stay soft. */
    void blend() { blend = true; }

    int vertexCount() { return count; }

    /** Adds one vertex; every three make a triangle. Pass NaN normals to have them computed from the face. */
    void vertex(int material, float[] p, float u, float v, float[] n, int argb) throws IOException {
        if (count >= MAX_VERTICES) throw new IOException("Model is too detailed (over " + MAX_VERTICES / 3 + " triangles)");
        if (count == colors.length) {
            data = Arrays.copyOf(data, data.length * 2);
            colors = Arrays.copyOf(colors, colors.length * 2);
            materials = Arrays.copyOf(materials, materials.length * 2);
        }
        int o = count * STRIDE;
        data[o] = p[0]; data[o + 1] = p[1]; data[o + 2] = p[2];
        data[o + 3] = u; data[o + 4] = v;
        data[o + 5] = n == null ? Float.NaN : n[0]; data[o + 6] = n == null ? Float.NaN : n[1]; data[o + 7] = n == null ? Float.NaN : n[2];
        colors[count] = argb;
        materials[count] = material;
        count++;
    }

    /**
     * @param nativeScale model units to blocks when the model was made at Minecraft scale (Blockbench: 1/16),
     *                    used as-is when that gives a hat-sized result; 0 always fits the hat to {@link #FIT_WIDTH}
     */
    HatMesh build(Front front, float nativeScale) throws IOException {
        int vertices = count - count % 3;
        if (vertices == 0) throw new IOException("Model has no visible faces");
        float[] p = new float[vertices * 3], n = new float[vertices * 3], uv = new float[vertices * 2];
        int[] c = Arrays.copyOf(colors, vertices);
        // Model axes are y-up; hat space is the head's: y down and -z toward the face. Both are rotations, never mirrors.
        float sx = front == Front.NEG_Z ? -1 : 1, sz = front == Front.NEG_Z ? 1 : -1;
        for (int i = 0; i < vertices; i++) {
            int o = i * STRIDE;
            p[i * 3] = data[o] * sx; p[i * 3 + 1] = -data[o + 1]; p[i * 3 + 2] = data[o + 2] * sz;
            n[i * 3] = data[o + 5] * sx; n[i * 3 + 1] = -data[o + 6]; n[i * 3 + 2] = data[o + 7] * sz;
        }
        fillFaceNormals(p, n, vertices);
        float height = fit(p, vertices, nativeScale);
        Atlas atlas = atlas();
        for (int t = 0; t < vertices; t += 3) placeUvs(atlas, uv, t);
        boolean translucent = atlas.softAlpha && (blend || hasSoftMajority(atlas));
        return new HatMesh(p, uv, n, c, atlas.pixels, atlas.width, atlas.height, translucent, height);
    }

    private static void fillFaceNormals(float[] p, float[] n, int vertices) {
        for (int t = 0; t < vertices; t += 3) {
            boolean missing = false;
            for (int k = 0; k < 3; k++) missing |= !Float.isFinite(n[(t + k) * 3]) || !Float.isFinite(n[(t + k) * 3 + 1]) || !Float.isFinite(n[(t + k) * 3 + 2]);
            if (!missing) continue;
            float ax = p[(t + 1) * 3] - p[t * 3], ay = p[(t + 1) * 3 + 1] - p[t * 3 + 1], az = p[(t + 1) * 3 + 2] - p[t * 3 + 2];
            float bx = p[(t + 2) * 3] - p[t * 3], by = p[(t + 2) * 3 + 1] - p[t * 3 + 1], bz = p[(t + 2) * 3 + 2] - p[t * 3 + 2];
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1e-12f) { nx = 0; ny = -1; nz = 0; len = 1; }
            for (int k = 0; k < 3; k++) { n[(t + k) * 3] = nx / len; n[(t + k) * 3 + 1] = ny / len; n[(t + k) * 3 + 2] = nz / len; }
        }
    }

    /** Scales the hat to a head and moves its base centre to the origin; returns its height in blocks. */
    private static float fit(float[] p, int vertices, float nativeScale) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < vertices; i++) {
            minX = Math.min(minX, p[i * 3]); maxX = Math.max(maxX, p[i * 3]);
            minY = Math.min(minY, p[i * 3 + 1]); maxY = Math.max(maxY, p[i * 3 + 1]);
            minZ = Math.min(minZ, p[i * 3 + 2]); maxZ = Math.max(maxZ, p[i * 3 + 2]);
        }
        float footprint = Math.max(maxX - minX, maxZ - minZ), tall = maxY - minY;
        float reach = Math.max(footprint, tall * 0.5f);
        float scale = nativeScale > 0 && reach * nativeScale >= 0.2f && reach * nativeScale <= 1.6f ? nativeScale
            : FIT_WIDTH / Math.max(1e-6f, footprint > tall * 0.25f ? footprint : tall);
        float cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
        for (int i = 0; i < vertices; i++) {
            p[i * 3] = (p[i * 3] - cx) * scale;
            p[i * 3 + 1] = (p[i * 3 + 1] - maxY) * scale;
            p[i * 3 + 2] = (p[i * 3 + 2] - cz) * scale;
        }
        return tall * scale;
    }

    // ------------------------------------------------------------------ atlas

    private record Slot(int y, int width, int height) {}
    private record Atlas(int[] pixels, int width, int height, List<Slot> slots, int whiteY, boolean softAlpha, int softPixels, int opaquePixels) {}

    /**
     * Textures stacked top to bottom, each edge pixel repeated once around it so nearest sampling at a seam
     * never picks up a neighbour, and a white block at the bottom for untextured surfaces. Too large a stack is
     * halved until it fits.
     */
    private Atlas atlas() {
        List<HatFormats.Image> images = new ArrayList<>(textures);
        for (int shrink = 0; shrink < 8; shrink++) {
            int width = 4, height = 4;
            for (HatFormats.Image image : images) { width = Math.max(width, image.width() + 2); height += image.height() + 2; }
            if (width <= MAX_ATLAS && height <= MAX_ATLAS) return pack(images, width, height);
            images = images.stream().map(MeshBuilder::half).toList();
        }
        return pack(List.of(), 4, 4);
    }

    private static Atlas pack(List<HatFormats.Image> images, int width, int height) {
        int[] pixels = new int[width * height];
        List<Slot> slots = new ArrayList<>();
        int y = 0, soft = 0, opaque = 0;
        for (HatFormats.Image image : images) {
            int w = image.width(), h = image.height();
            for (int py = -1; py <= h; py++) {
                for (int px = -1; px <= w; px++) {
                    int argb = image.argb()[Math.clamp(py, 0, h - 1) * w + Math.clamp(px, 0, w - 1)];
                    pixels[(y + 1 + py) * width + 1 + px] = argb;
                    if (px < 0 || py < 0 || px >= w || py >= h) continue;
                    int a = argb >>> 24;
                    if (a > 8 && a < 247) soft++;
                    else if (a >= 247) opaque++;
                }
            }
            slots.add(new Slot(y + 1, w, h));
            y += h + 2;
        }
        int whiteY = height - 4;
        for (int py = whiteY; py < height; py++) Arrays.fill(pixels, py * width, py * width + 4, 0xFFFFFFFF);
        return new Atlas(pixels, width, height, slots, whiteY, soft > 0, soft, opaque);
    }

    /** Blend only when soft edges are more than a sprinkle: cut-out sorts correctly and stays sharp. */
    private static boolean hasSoftMajority(Atlas atlas) {
        return atlas.softPixels > Math.max(64, (atlas.softPixels + atlas.opaquePixels) / 20);
    }

    private static HatFormats.Image half(HatFormats.Image image) {
        int w = Math.max(1, image.width() / 2), h = Math.max(1, image.height() / 2);
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * w + x] = image.argb()[Math.min(image.height() - 1, y * 2) * image.width() + Math.min(image.width() - 1, x * 2)];
        return new HatFormats.Image(out, w, h);
    }

    /**
     * Moves one triangle's uvs into its texture's place in the atlas. A triangle lying wholly in another
     * repeat of the texture (u from 1 to 2, say) is shifted back; one spanning repeats is clamped.
     */
    private void placeUvs(Atlas atlas, float[] uv, int t) {
        int material = materials[t];
        if (material == SOLID || material >= atlas.slots.size()) {
            for (int k = 0; k < 3; k++) { uv[(t + k) * 2] = 2f / atlas.width; uv[(t + k) * 2 + 1] = (atlas.whiteY + 2f) / atlas.height; }
            return;
        }
        float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE;
        for (int k = 0; k < 3; k++) { minU = Math.min(minU, data[(t + k) * STRIDE + 3]); minV = Math.min(minV, data[(t + k) * STRIDE + 4]); }
        float shiftU = Float.isFinite(minU) ? (float) Math.floor(minU + 1e-4f) : 0, shiftV = Float.isFinite(minV) ? (float) Math.floor(minV + 1e-4f) : 0;
        Slot slot = atlas.slots.get(material);
        for (int k = 0; k < 3; k++) {
            float u = data[(t + k) * STRIDE + 3], v = data[(t + k) * STRIDE + 4];
            u = Float.isFinite(u) ? Math.clamp(u - shiftU, 0f, 1f) : 0f;
            v = Float.isFinite(v) ? Math.clamp(v - shiftV, 0f, 1f) : 0f;
            uv[(t + k) * 2] = (1 + u * slot.width) / atlas.width;
            uv[(t + k) * 2 + 1] = (slot.y + v * slot.height) / atlas.height;
        }
    }
}
