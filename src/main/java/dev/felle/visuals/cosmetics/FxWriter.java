package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;

/** Emits additive cosmetic_fx quads: camera-facing sprites and flat strips. */
final class FxWriter {
    static final int GLOW = 0, STAR = 1, CRESCENT = 2, FLAME = 3, BOLT = 4, LINE = 5, EMBER = 6, EDGE = 7, SPIRAL = 8, PETAL = 9, CURTAIN = 10, PIXEL = 11, DROP = 12, SMOKE = 13;
    static final int CINDER = 14, BUBBLE = 15, SHARD = 16;
    private static final long START = System.nanoTime();
    private final PoseStack.Pose pose;
    private final VertexConsumer out;
    /** Model units to the units of the transformed position, which billboards are sized in. */
    private final float scale;

    FxWriter(PoseStack.Pose pose, VertexConsumer out) {
        this.pose = pose;
        this.out = out;
        this.scale = pose.pose().getScale(new Vector3f()).x;
    }

    /** A camera-facing sprite of half width {@code size}; {@code aspect} stretches it vertically. */
    void sprite(float[] at, float size, float aspect, int shape, int seed, int rgb, float alpha) {
        if (alpha < 0.004f || size <= 0f) return;
        int color = argb(rgb, alpha);
        int half = Math.clamp(Math.round(size * scale * 1000f), 1, Short.MAX_VALUE);
        int stretch = Math.clamp(Math.round(aspect * 100f), 1, Short.MAX_VALUE);
        corner(at, -1, -1, shape, seed, color, half, stretch);
        corner(at, 1, -1, shape, seed, color, half, stretch);
        corner(at, 1, 1, shape, seed, color, half, stretch);
        corner(at, -1, 1, shape, seed, color, half, stretch);
    }

    /** A flat strip from a (local y = -1) to b (y = 1), lying in the plane with normal n; local x runs across. */
    void strip(float[] a, float[] b, float widthA, float widthB, float[] n, int shape, int seed, int rgb, float alpha) {
        if (alpha < 0.004f) return;
        float dx = b[0]-a[0], dy = b[1]-a[1], dz = b[2]-a[2];
        float x = dy*n[2]-dz*n[1], y = dz*n[0]-dx*n[2], z = dx*n[1]-dy*n[0];
        float length = (float)Math.sqrt(x*x+y*y+z*z);
        if (length < 1e-7f) return;
        float start = widthA/length, end = widthB/length;
        int color = argb(rgb, alpha);
        vertex(a[0]-start*x,a[1]-start*y,a[2]-start*z,-1,-1,shape,seed,color);
        vertex(a[0]+start*x,a[1]+start*y,a[2]+start*z, 1,-1,shape,seed,color);
        vertex(b[0]+end*x,b[1]+end*y,b[2]+end*z, 1,1,shape,seed,color);
        vertex(b[0]-end*x,b[1]-end*y,b[2]-end*z,-1,1,shape,seed,color);
    }

    /** Connected strips through a polyline, e.g. bolts and orbit arcs. */
    void polyline(float[][] points, float width, float[] n, int shape, int seed, int rgb, float alpha) {
        for (int i = 0; i + 1 < points.length; i++) strip(points[i], points[i + 1], width, width, n, shape, seed, rgb, alpha);
    }

    /**
     * A band of quads between two polylines, e.g. an aurora curtain standing on a wing's edge. Across the whole
     * band local x runs -1..1; y runs from the base line (-1) to the top line (1).
     */
    void ribbon(float[][] base, float[][] top, int shape, int seed, int rgb, float alpha) {
        if (alpha < 0.004f) return;
        int color = argb(rgb, alpha), last = base.length - 1;
        for (int i = 0; i < last; i++) {
            float u0 = -1f + 2f * i / last, u1 = -1f + 2f * (i + 1) / last;
            vertex(base[i], u0, -1, shape, seed, color);
            vertex(base[i + 1], u1, -1, shape, seed, color);
            vertex(top[i + 1], u1, 1, shape, seed, color);
            vertex(top[i], u0, 1, shape, seed, color);
        }
    }

    private void corner(float[] at, float u, float v, int shape, int seed, int color, int half, int stretch) {
        out.addVertex(pose, at[0], at[1], at[2]).setColor(color).setUv(u, v).setUv1(shape, seed & 0x7FFF)
            .setUv2(half, stretch).setNormal(pose, 0, 0, 1);
    }

    private void vertex(float[] p, float u, float v, int shape, int seed, int color) {
        vertex(p[0],p[1],p[2],u,v,shape,seed,color);
    }

    private void vertex(float x, float y, float z, float u, float v, int shape, int seed, int color) {
        out.addVertex(pose, x,y,z).setColor(color).setUv(u, v).setUv1(shape, seed & 0x7FFF)
            .setUv2(0, 0).setNormal(pose, 0, 0, 1);
    }

    /** Development only: the dev Cosmetics Lab pins the clock here (by reflection) for repeatable captures; NaN runs live. */
    static volatile float fixedSeconds = Float.NaN;

    /** Animation clock shared by every cosmetic; wrapped so float trigonometry stays precise. */
    static float seconds() {
        float fixed = fixedSeconds;
        if (!Float.isNaN(fixed)) return fixed;
        return (float) (((System.nanoTime() - START) * 1e-9) % 3600.0);
    }

    /** Stable pseudo-random value in [0, 1) for effect placement. */
    static float hash(int a, int b, int c) {
        int n = a * 374761393 + b * 668265263 + c * 982451653;
        n = (n ^ (n >>> 13)) * 1274126177;
        return ((n ^ (n >>> 16)) & 0xFFFF) / 65536f;
    }

    static int argb(int rgb, float alpha) {
        return Math.round(Math.clamp(alpha, 0f, 1f) * 255f) << 24 | (rgb & 0xFFFFFF);
    }
}
