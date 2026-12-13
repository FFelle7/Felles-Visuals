package dev.felle.visuals.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/**
 * Fixed-capacity, camera-relative quad mesh rewritten each frame without allocating. Emits either the
 * entity vertex layout (for vanilla's decal/shadow pipeline) or position-uv-colour (for our own shaders).
 */
public final class WorldMesh implements SubmitNodeCollector.CustomGeometryRenderer {
    private static final int FULL_BRIGHT = 15728880;
    private final boolean entityLayout;
    private final float[] data; // x y z u v per vertex
    private final int[] colors;
    private final Vector3f scratch = new Vector3f();
    private int size;

    public WorldMesh(int quads, boolean entityLayout) {
        this.entityLayout = entityLayout;
        data = new float[quads * 4 * 5];
        colors = new int[quads * 4];
    }

    public void clear() { size = 0; }
    public int vertices() { return size; }
    public boolean full() { return size + 4 > colors.length; }

    public void vertex(float x, float y, float z, float u, float v, int argb) {
        if (size == colors.length) return;
        int o = size * 5;
        data[o] = x; data[o + 1] = y; data[o + 2] = z; data[o + 3] = u; data[o + 4] = v;
        colors[size++] = argb;
    }

    /** A flat, horizontal quad centred on (x, y, z), rotated by {@code yaw} radians; uv covers one atlas cell. */
    public void flat(float x, float y, float z, float halfW, float halfL, float yaw, float u0, float v0, float u1, float v1, int argb) {
        if (full()) return;
        float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
        float ax = c * halfW, az = s * halfW, bx = -s * halfL, bz = c * halfL;
        vertex(x - ax - bx, y, z - az - bz, u0, v0, argb);
        vertex(x - ax + bx, y, z - az + bz, u0, v1, argb);
        vertex(x + ax + bx, y, z + az + bz, u1, v1, argb);
        vertex(x + ax - bx, y, z + az - bz, u1, v0, argb);
    }

    @Override public void render(PoseStack.Pose pose, VertexConsumer out) {
        for (int i = 0, o = 0; i < size; i++, o += 5) {
            pose.pose().transformPosition(data[o], data[o + 1], data[o + 2], scratch);
            if (entityLayout)
                out.addVertex(scratch.x, scratch.y, scratch.z, colors[i], data[o + 3], data[o + 4], OverlayTexture.NO_OVERLAY, FULL_BRIGHT, 0f, 1f, 0f);
            else out.addVertex(scratch.x, scratch.y, scratch.z).setUv(data[o + 3], data[o + 4]).setColor(colors[i]);
        }
    }
}
