package dev.felle.visuals.killlab;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/**
 * A dying body taken apart: every skin texel of the model becomes one particle that keeps the texel's own colour and
 * leaves the moment the falling front reaches it. Particles shrink instead of fading, so they stay opaque and need no
 * sorting, and a whole body costs a few thousand small quads for about two seconds.
 */
public final class PixelDust {
    /** Seconds the front takes from the head to the feet; shorter than vanilla's one-second death. */
    static final float SWEEP_SECONDS = 0.82f;
    private static final int MAX_PIXELS_PER_BODY = 6000, MAX_BODIES = 16;
    private static final Map<Integer, Body> BODIES = new HashMap<>();
    private static final List<Body> FINISHED = new ArrayList<>();
    private static final java.util.random.RandomGenerator RANDOM = java.util.random.RandomGenerator.getDefault();
    private static long frame;

    private PixelDust() {}

    /** One body coming apart. */
    public static final class Body {
        final long startNanos = System.nanoTime();
        final double feetY;
        final float height;
        final int hotColor;
        final int light;
        final float spread;
        final List<Group> groups = new ArrayList<>();
        /** The one frame whose model pose is taken apart. */
        private long captureFrame = -1;

        Body(double feetY, float height, int hotColor, int light, float spread) {
            this.feetY = feetY;
            this.height = height;
            this.hotColor = hotColor;
            this.light = light;
            this.spread = spread;
        }

        float seconds() { return (System.nanoTime() - startNanos) / 1e9f; }

        /** World height of the front right now: above the head at the start, below the feet at the end. */
        double frontY() {
            float p = Math.clamp(seconds() / SWEEP_SECONDS, 0f, 1f);
            return feetY + (height + 0.2f) * (1f - p) - 0.14f * p;
        }

        boolean capturesThisFrame() {
            if (captureFrame < 0) captureFrame = frame;
            return captureFrame == frame;
        }

        Group group(Identifier texture, RenderType type) {
            for (Group group : groups) if (group.texture.equals(texture)) return group;
            Group group = new Group(texture, type);
            groups.add(group);
            return group;
        }

        int pixels() {
            int n = 0;
            for (Group group : groups) n += group.count;
            return n;
        }
    }

    /** The texels of one texture, in flat arrays. Positions are world coordinates relative to the group's origin. */
    static final class Group {
        final Identifier texture;
        final RenderType type;
        final Mesh mesh = new Mesh();
        float[] data = new float[64 * FIELDS];
        int count;
        double originX = Double.NaN, originY, originZ;

        private static final int FIELDS = 12;
        private static final int X = 0, Y = 1, Z = 2, VX = 3, VY = 4, VZ = 5, U = 6, V = 7, BIRTH = 8, LIFE = 9, SIZE = 10, SPIN = 11;

        Group(Identifier texture, RenderType type) { this.texture = texture; this.type = type; }

        void add(double x, double y, double z, float u, float v, float nx, float ny, float nz, float size, double top, float bodyHeight, float spread) {
            if (Double.isNaN(originX)) { originX = x; originY = y; originZ = z; }
            if ((count + 1) * FIELDS > data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
            int o = count++ * FIELDS;
            float birth = (float) (top - y) / Math.max(0.2f, bodyHeight) * SWEEP_SECONDS;
            float speed = 0.28f + RANDOM.nextFloat() * 0.5f;
            data[o + X] = (float) (x - originX); data[o + Y] = (float) (y - originY); data[o + Z] = (float) (z - originZ);
            data[o + VX] = (nx * speed + (RANDOM.nextFloat() - 0.5f) * 0.55f) * spread;
            data[o + VY] = ny * speed * 0.5f + 0.25f + RANDOM.nextFloat() * 0.75f;
            data[o + VZ] = (nz * speed + (RANDOM.nextFloat() - 0.5f) * 0.55f) * spread;
            data[o + U] = u; data[o + V] = v;
            data[o + BIRTH] = Math.max(0f, birth + (RANDOM.nextFloat() - 0.5f) * 0.05f);
            data[o + LIFE] = 0.65f + RANDOM.nextFloat() * 0.95f;
            data[o + SIZE] = size;
            data[o + SPIN] = RANDOM.nextFloat() * (float) Math.PI;
        }

    }

    public static Body begin(int id, double x, double feetY, double z, float height, int hotColor, float spread) {
        if (BODIES.size() >= MAX_BODIES) return null;
        var level = Minecraft.getInstance().level;
        int light = level == null ? 15728880 : net.minecraft.util.LightCoordsUtil.getLightCoords(level, net.minecraft.core.BlockPos.containing(x, feetY + height * 0.5, z));
        Body body = new Body(feetY, height, hotColor, light, spread);
        BODIES.put(id, body);
        return body;
    }

    public static Body body(int id) { return BODIES.isEmpty() ? null : BODIES.get(id); }

    static void clear() { BODIES.clear(); FINISHED.clear(); }

    /** Takes the quads of one model part list apart into texels, at the pose the model has right now. */
    static final class Capture implements VertexConsumer {
        private final Body body;
        private final Group group;
        private final double cameraX, cameraY, cameraZ;
        private final int textureWidth, textureHeight;
        private final float[] x = new float[4], y = new float[4], z = new float[4], u = new float[4], v = new float[4];
        private int index;

        Capture(Body body, Group group, double cameraX, double cameraY, double cameraZ, int textureWidth, int textureHeight) {
            this.body = body;
            this.group = group;
            this.cameraX = cameraX;
            this.cameraY = cameraY;
            this.cameraZ = cameraZ;
            this.textureWidth = textureWidth;
            this.textureHeight = textureHeight;
        }

        @Override public VertexConsumer addVertex(float vx, float vy, float vz) { x[index] = vx; y[index] = vy; z[index] = vz; return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv(float uu, float vv) { u[index] = uu; v[index] = vv; return this; }
        @Override public VertexConsumer setUv1(int a, int b) { return this; }
        @Override public VertexConsumer setUv2(int a, int b) { return this; }
        @Override public VertexConsumer setUv3(float a, float b) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
        @Override public VertexConsumer setNormal(float nx, float ny, float nz) {
            if (++index == 4) { quad(); index = 0; }
            return this;
        }

        private void quad() {
            int columns = texels(Math.abs(u[1] - u[0]) + Math.abs(u[2] - u[3]), Math.abs(v[1] - v[0]) + Math.abs(v[2] - v[3]));
            int rows = texels(Math.abs(u[3] - u[0]) + Math.abs(u[2] - u[1]), Math.abs(v[3] - v[0]) + Math.abs(v[2] - v[1]));
            if (body.pixels() + columns * rows > MAX_PIXELS_PER_BODY) return;
            float ex = x[1] - x[0], ey = y[1] - y[0], ez = z[1] - z[0], fx = x[3] - x[0], fy = y[3] - y[0], fz = z[3] - z[0];
            float nx = ey * fz - ez * fy, ny = ez * fx - ex * fz, nz = ex * fy - ey * fx;
            float length = Math.max(1e-6f, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
            nx /= length; ny /= length; nz /= length;
            float size = Math.max((float) Math.sqrt(ex * ex + ey * ey + ez * ez) / columns, (float) Math.sqrt(fx * fx + fy * fy + fz * fz) / rows);
            double top = body.feetY + body.height + 0.2f;
            for (int r = 0; r < rows; r++) {
                float t = (r + 0.5f) / rows;
                for (int c = 0; c < columns; c++) {
                    float s = (c + 0.5f) / columns;
                    float wa = (1 - s) * (1 - t), wb = s * (1 - t), wc = s * t, wd = (1 - s) * t;
                    group.add(cameraX + wa * x[0] + wb * x[1] + wc * x[2] + wd * x[3],
                        cameraY + wa * y[0] + wb * y[1] + wc * y[2] + wd * y[3],
                        cameraZ + wa * z[0] + wb * z[1] + wc * z[2] + wd * z[3],
                        wa * u[0] + wb * u[1] + wc * u[2] + wd * u[3], wa * v[0] + wb * v[1] + wc * v[2] + wd * v[3],
                        nx, ny, nz, size, top, body.height + 0.2f, body.spread);
                }
            }
        }

        /** How many texels a span of the texture covers, from its size along each axis. */
        private int texels(float spanU, float spanV) {
            return Math.clamp(Math.round(Math.max(spanU * 0.5f * textureWidth, spanV * 0.5f * textureHeight)), 1, 64);
        }
    }

    /** Advances and draws everything; called once a frame from the level pass. */
    static void render(LevelRenderContext context, float dt) {
        frame++;
        if (BODIES.isEmpty()) return;
        var camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.orientation == null) return;
        Vector3f right = camera.orientation.transform(new Vector3f(1, 0, 0)), up = camera.orientation.transform(new Vector3f(0, 1, 0));
        SubmitNodeCollector collector = context.submitNodeCollector();
        FINISHED.clear();
        for (Body body : BODIES.values()) {
            boolean anyAlive = body.seconds() < SWEEP_SECONDS;
            float seconds = body.seconds();
            int hot = body.hotColor;
            for (Group group : body.groups) {
                if (group.count == 0) continue;
                boolean alive = simulate(group, seconds, dt, camera.pos.x, camera.pos.y, camera.pos.z, right, up, hot, body.light);
                anyAlive |= alive;
                if (group.mesh.count > 0) collector.submitCustomGeometry(context.poseStack(), group.type, group.mesh);
            }
            if (!anyAlive) FINISHED.add(body);
        }
        if (!FINISHED.isEmpty()) BODIES.values().removeAll(FINISHED);
    }

    private static boolean simulate(Group g, float seconds, float dt, double camX, double camY, double camZ, Vector3f right, Vector3f up, int hot, int light) {
        float[] d = g.data;
        Mesh mesh = g.mesh;
        mesh.begin(g.count, light);
        float ox = (float) (g.originX - camX), oy = (float) (g.originY - camY), oz = (float) (g.originZ - camZ);
        boolean alive = false;
        float drag = (float) Math.exp(-dt * 1.3f);
        for (int i = 0, o = 0; i < g.count; i++, o += Group.FIELDS) {
            float age = seconds - d[o + Group.BIRTH];
            float life = d[o + Group.LIFE];
            if (age < 0f) { alive = true; continue; }
            if (age >= life) continue;
            alive = true;
            // Ash on warm air: it rises and wanders; slowly at first, as each texel lets go.
            float wander = (float) Math.sin(seconds * 3.1f + d[o + Group.SPIN] * 5f) * 0.55f;
            d[o + Group.VX] = d[o + Group.VX] * drag + wander * dt;
            d[o + Group.VY] = d[o + Group.VY] * drag + 0.55f * dt;
            d[o + Group.VZ] = d[o + Group.VZ] * drag + (float) Math.cos(seconds * 2.7f + d[o + Group.SPIN] * 3f) * 0.55f * dt;
            d[o + Group.X] += d[o + Group.VX] * dt;
            d[o + Group.Y] += d[o + Group.VY] * dt;
            d[o + Group.Z] += d[o + Group.VZ] * dt;
            float k = age / life;
            float half = d[o + Group.SIZE] * 0.58f * (1f - k * k * k);
            float heat = Math.max(0f, 1f - age / 0.28f);
            float spin = d[o + Group.SPIN] + age * 3f;
            float c = (float) Math.cos(spin) * half, s = (float) Math.sin(spin) * half;
            float ax = right.x * c + up.x * s, ay = right.y * c + up.y * s, az = right.z * c + up.z * s;
            float bx = -right.x * s + up.x * c, by = -right.y * s + up.y * c, bz = -right.z * s + up.z * c;
            mesh.quad(ox + d[o + Group.X], oy + d[o + Group.Y], oz + d[o + Group.Z], ax, ay, az, bx, by, bz,
                d[o + Group.U], d[o + Group.V], Math.round(heat * heat * 255f) << 24 | hot);
        }
        return alive;
    }

    /** Camera-relative quads in the entity vertex layout. */
    private static final class Mesh implements SubmitNodeCollector.CustomGeometryRenderer {
        private float[] v = new float[0];
        private int[] color = new int[0];
        int count;
        private int light;

        void begin(int capacity, int light) {
            this.light = light;
            count = 0;
            if (color.length < capacity) { v = new float[capacity * 14]; color = new int[capacity]; }
        }

        void quad(float x, float y, float z, float ax, float ay, float az, float bx, float by, float bz, float u, float w, int argb) {
            int o = count * 14;
            v[o] = x - ax - bx; v[o + 1] = y - ay - by; v[o + 2] = z - az - bz;
            v[o + 3] = x + ax - bx; v[o + 4] = y + ay - by; v[o + 5] = z + az - bz;
            v[o + 6] = x + ax + bx; v[o + 7] = y + ay + by; v[o + 8] = z + az + bz;
            v[o + 9] = x - ax + bx; v[o + 10] = y - ay + by; v[o + 11] = z - az + bz;
            v[o + 12] = u; v[o + 13] = w;
            color[count++] = argb;
        }

        @Override public void render(PoseStack.Pose pose, VertexConsumer out) {
            var matrix = pose.pose();
            for (int i = 0, o = 0; i < count; i++, o += 14) {
                for (int corner = 0; corner < 4; corner++) {
                    out.addVertex(matrix, v[o + corner * 3], v[o + corner * 3 + 1], v[o + corner * 3 + 2])
                        .setColor(color[i]).setUv(v[o + 12], v[o + 13]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0f, 1f, 0f);
                }
            }
        }
    }
}
