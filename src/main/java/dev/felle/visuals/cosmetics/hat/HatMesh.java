package dev.felle.visuals.cosmetics.hat;

/**
 * An imported hat, ready to draw: triangles in hat space over one texture atlas. Hat space is the head's own
 * (blocks, y down, -z the face) with the origin at the centre of the hat's base, so it rests on the head's top.
 * Pure data and immutable by convention; the arrays are never written after the mesh is built.
 */
public final class HatMesh {
    /** x, y, z per vertex; every three vertices form a triangle. */
    final float[] positions;
    /** u, v per vertex, in atlas space. */
    final float[] uvs;
    /** x, y, z per vertex. */
    final float[] normals;
    /** ARGB per vertex, multiplied with the texture. */
    final int[] colors;
    final int[] atlas;
    final int atlasWidth, atlasHeight;
    final boolean translucent;
    final float height;

    HatMesh(float[] positions, float[] uvs, float[] normals, int[] colors, int[] atlas, int atlasWidth, int atlasHeight,
            boolean translucent, float height) {
        this.positions = positions;
        this.uvs = uvs;
        this.normals = normals;
        this.colors = colors;
        this.atlas = atlas;
        this.atlasWidth = atlasWidth;
        this.atlasHeight = atlasHeight;
        this.translucent = translucent;
        this.height = height;
    }

    /** Cross-sections in {@link #profile()}, from the lowest to the highest. */
    public static final int PROFILE_LEVELS = 5;
    private float[][] profile;

    /**
     * The model's outline in {@value #PROFILE_LEVELS} horizontal cuts: each is {y, then how far the cut reaches in the
     * eight directions 45 degrees apart, starting at +x and turning toward +z}. Empty for a model without triangles.
     * Computed once, on the client thread.
     */
    public float[][] profile() {
        if (profile != null) return profile;
        if (colors.length < 3) return profile = new float[0][];
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
        for (int v = 0; v < colors.length; v++) {
            low = Math.min(low, positions[v * 3 + 1]);
            high = Math.max(high, positions[v * 3 + 1]);
        }
        float inset = (high - low) * 0.001f;
        float[][] cuts = new float[PROFILE_LEVELS][9];
        for (int level = 0; level < PROFILE_LEVELS; level++) {
            float y = Math.clamp(low + (high - low) * level / (PROFILE_LEVELS - 1), low + inset, high - inset);
            float[] cut = cuts[level];
            java.util.Arrays.fill(cut, -Float.MAX_VALUE);
            cut[0] = low + (high - low) * level / (PROFILE_LEVELS - 1);
            for (int t = 0; t + 2 < colors.length; t += 3) for (int edge = 0; edge < 3; edge++) {
                int a = (t + edge) * 3, b = (t + (edge + 1) % 3) * 3;
                float ya = positions[a + 1], yb = positions[b + 1];
                if (ya == yb || (ya - y) * (yb - y) > 0) continue;
                float k = (y - ya) / (yb - ya);
                reach(cut, positions[a] + (positions[b] - positions[a]) * k, positions[a + 2] + (positions[b + 2] - positions[a + 2]) * k);
            }
            // A cut through empty air (separate pieces) keeps the shape below it.
            if (cut[1] == -Float.MAX_VALUE) {
                float height = cut[0];
                if (level > 0) System.arraycopy(cuts[level - 1], 1, cut, 1, 8);
                else java.util.Arrays.fill(cut, 1, 9, 0f);
                cut[0] = height;
            }
        }
        return profile = cuts;
    }

    private static void reach(float[] cut, float x, float z) {
        float d = 0.70710678f;
        float[] along = {x, (x + z) * d, z, (z - x) * d, -x, -(x + z) * d, -z, (x - z) * d};
        for (int i = 0; i < 8; i++) cut[1 + i] = Math.max(cut[1 + i], along[i]);
    }

    public int vertexCount() { return colors.length; }

    public int triangleCount() { return colors.length / 3; }

    public int atlasWidth() { return atlasWidth; }

    public int atlasHeight() { return atlasHeight; }

    /** ARGB, row by row from the top. */
    public int atlasPixel(int x, int y) { return atlas[y * atlasWidth + x]; }

    /** True when the texture has see-through pixels that need blending rather than a cut-out. */
    public boolean translucent() { return translucent; }

    /** How far the hat rises above its base, in blocks. */
    public float height() { return height; }

    /** The widest the hat reaches across, in blocks. */
    public float width() {
        float reach = 0;
        for (int v = 0; v < colors.length; v++) reach = Math.max(reach, Math.max(Math.abs(positions[v * 3]), Math.abs(positions[v * 3 + 2])));
        return reach * 2;
    }

    public float x(int vertex) { return positions[vertex * 3]; }
    public float y(int vertex) { return positions[vertex * 3 + 1]; }
    public float z(int vertex) { return positions[vertex * 3 + 2]; }
    public float u(int vertex) { return uvs[vertex * 2]; }
    public float v(int vertex) { return uvs[vertex * 2 + 1]; }
    public float nx(int vertex) { return normals[vertex * 3]; }
    public float ny(int vertex) { return normals[vertex * 3 + 1]; }
    public float nz(int vertex) { return normals[vertex * 3 + 2]; }
    public int color(int vertex) { return colors[vertex]; }
}
