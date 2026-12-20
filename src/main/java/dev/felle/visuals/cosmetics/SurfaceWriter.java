package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/** Emits cosmetic_surface vertices: style and part travel in UV1, the tint and a shading scalar in Color. */
final class SurfaceWriter {
    static final int MEMBRANE = 0, BONE = 1, BAND = 2, TAIL = 3, GEM = 4, CAPE = 5, HAT = 6, FEATHER = 7, GEAR = 8;
    private final PoseStack.Pose pose;
    private final VertexConsumer out;
    private final int light;
    private int style, part, rgb;

    SurfaceWriter(PoseStack.Pose pose, VertexConsumer out, int light) {
        this.pose = pose;
        this.out = out;
        this.light = light;
    }

    SurfaceWriter material(CosmeticStyle style, int part, int rgb) {
        return material(style.id, part, rgb);
    }

    /** Hats put their material kind (gold, straw, ...) in the style slot; see hat() in cosmetic_surface.fsh. */
    SurfaceWriter material(int style, int part, int rgb) {
        this.style = style;
        this.part = part;
        this.rgb = rgb & 0xFFFFFF;
        return this;
    }

    void vertex(float[] p, float u, float v, float[] n, float shade) {
        mirroredVertex(p, u, v, n, shade, 1);
    }

    void mirroredVertex(float[] p, float u, float v, float[] n, float shade, int side) {
        int alpha = Math.round(Math.clamp(shade, 0f, 1f) * 255f);
        out.addVertex(pose, side * p[0], p[1], p[2]).setColor(alpha << 24 | rgb).setUv(u, v)
            .setUv1(style, part).setLight(light).setNormal(pose, side * n[0], n[1], n[2]);
    }

    private static final ThreadLocal<float[][][]> RINGS = ThreadLocal.withInitial(() -> new float[21][4][3]);
    private final float[] faceNormal = new float[3];

    float[][][] rings(int count) {
        float[][][] points = RINGS.get();
        if (points.length < count) RINGS.set(points = new float[count][4][3]);
        return points;
    }

    /** Same flat shading and winding as quad(), with no copied corners or temporary UV arrays. */
    void rib(float[] a, float[] b, float[] c, float[] d, float u, float end, float v, float far, int side) {
        float x=b[0]-a[0], y=b[1]-a[1], z=b[2]-a[2];
        float dx=c[0]-a[0], dy=c[1]-a[1], dz=c[2]-a[2];
        float nx=y*dz-z*dy, ny=z*dx-x*dz, nz=x*dy-y*dx;
        float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
        float inv=len<1e-7f ? 0f : side/len;
        faceNormal[0]=nx*inv;
        faceNormal[1]=ny*inv;
        faceNormal[2]=inv==0f ? 1f : nz*inv;
        mirroredVertex(a,u,v,faceNormal,1f,side);
        mirroredVertex(b,end,v,faceNormal,1f,side);
        mirroredVertex(c,end,far,faceNormal,1f,side);
        mirroredVertex(d,u,far,faceNormal,1f,side);
    }

    /** A flat quad with one normal; corners are given in order around the face. */
    void quad(float[] a, float[] b, float[] c, float[] d, float[] uv, float shade) {
        float[] n = Vec.normal(a, b, c);
        vertex(a, uv[0], uv[1], n, shade);
        vertex(b, uv[2], uv[3], n, shade);
        vertex(c, uv[4], uv[5], n, shade);
        vertex(d, uv[6], uv[7], n, shade);
    }

    /** Triangles go through the quad pipeline as quads with a repeated corner. */
    void triangle(float[] a, float[] b, float[] c, float[] uv, float shade) {
        quad(a, b, c, c, new float[] {uv[0], uv[1], uv[2], uv[3], uv[4], uv[5], uv[4], uv[5]}, shade);
    }
}
