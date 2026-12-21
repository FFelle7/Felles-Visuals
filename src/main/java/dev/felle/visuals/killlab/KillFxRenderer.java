package dev.felle.visuals.killlab;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws Kill Lab effects at two levels of "material": energy (orbs, flames, rings, bolts, sparks) as
 * additive light through a dedicated shader with white-hot cores and coloured halos; and matter (shards,
 * confetti, glitch blocks) as real tumbling 3D pieces lit by the world's light and shaded like blocks.
 */
final class KillFxRenderer {
    static void registerPipelines() {
        RenderPipelines.registerOptional(FX_PIPELINE);
        RenderPipelines.registerOptional(TOP_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(FX_OIT);
        dev.felle.visuals.render.OitPipelines.register(TOP_OIT);
    }

    private static final RenderPipeline FX_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/kill_fx"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        // rgb adds light; alpha veils what lies behind, so smoke can darken and bursts read against a bright sky.
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        .withCull(false)
        .build();
    private static final net.minecraft.client.renderer.oit.OitPipelineSet FX_OIT = dev.felle.visuals.render.OitPipelines.build("fellesvisuals_kill_fx",
        RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), true, false);
    private static final RenderType FX = RenderType.create("fellesvisuals_kill_fx",
        RenderSetup.builder(FX_PIPELINE).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING).setOitPipelines(FX_OIT).createRenderSetup());
    /** Drawn over bodies, so the flash of a blow is never cut in half by the head it landed on. */
    private static final RenderPipeline TOP_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/kill_fx_top"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        .withCull(false)
        .build();
    private static final net.minecraft.client.renderer.oit.OitPipelineSet TOP_OIT = dev.felle.visuals.render.OitPipelines.build("fellesvisuals_kill_fx_top",
        RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/kill_fx"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), false, false);
    private static final RenderType TOP = RenderType.create("fellesvisuals_kill_fx_top",
        RenderSetup.builder(TOP_PIPELINE).setOitPipelines(TOP_OIT).createRenderSetup());
    private static final RenderType SOLID = RenderTypes.entitySolid(Identifier.fromNamespaceAndPath("fellesvisuals", "textures/effect/white.png"));
    private static final int FULL_BRIGHT = 15728880;
    /** Mirrored by kill_fx.fsh: a fine ring on the ground. */
    private static final int GROUND_SHAPE = 8;

    private final WorldMesh fx = new WorldMesh(6000, false), top = new WorldMesh(1500, false);
    private final SolidMesh solid = new SolidMesh(4000 * 4);
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f scratch = new Vector3f();

    void render(LevelRenderContext context, KillParticles p) {
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.orientation == null) return;
        ClientLevel level = Minecraft.getInstance().level;
        double cx = camera.pos.x, cy = camera.pos.y, cz = camera.pos.z;
        Vector3f right = camera.orientation.transform(new Vector3f(1, 0, 0)), up = camera.orientation.transform(new Vector3f(0, 1, 0));
        fx.clear();
        top.clear();
        solid.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < p.capacity(); i++) {
            float alpha = p.alpha(i);
            if (alpha <= 0.01f) continue;
            float x = (float) (p.x(i) - cx), y = (float) (p.y(i) - cy), z = (float) (p.z(i) - cz), s = p.size(i);
            int base = p.color(i), rgb = base & 0xFFFFFF;
            if (p.cooling(i)) rgb = KillParticles.cooled(rgb, p.lifeRatio(i));
            float strength = ((base >>> 24) & 255) / 255f * alpha;
            int shape = p.shape(i);
            if (shape == KillParticles.SHARD || shape == KillParticles.SQUARE) {
                int light = shape == KillParticles.SQUARE || level == null ? FULL_BRIGHT
                        : LightCoordsUtil.getLightCoords(level, pos.set(p.x(i), p.y(i), p.z(i)));
                cube(x, y, z, s * (shape == KillParticles.SQUARE ? 1f : 0.5f), p.thin(i) ? 0.12f : 1f, p, i, rgb, alpha, light);
                continue;
            }
            int color = Math.round(Math.min(1f, strength) * 255) << 24 | rgb;
            WorldMesh mesh = p.onTop(i) ? top : fx;
            GroundPatch ground = p.ground(i);
            if (p.flat(i) && ground != null) {
                groundRing(ground, p.x(i), p.y(i), p.z(i), s, cx, cy, cz, color);
            } else if (p.flat(i)) {
                fx.flat(x, y, z, s, s, 0f, KillParticles.RING * 10 - 1, -1, KillParticles.RING * 10 + 1, 1, color);
            } else if (shape == KillParticles.BOLT) {
                strip(mesh, x, y, z, p.endX(i), p.endY(i), p.endZ(i), Math.max(0.08f, s * 2.2f), KillParticles.BOLT, color);
            } else if (shape == KillParticles.SPARK) {
                // Sparks streak along their motion (a short motion-blur trail).
                float vx = p.vx(i), vy = p.vy(i), vz = p.vz(i);
                float len = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
                float trail = Math.min(0.5f, len * 0.045f) + s;
                float k = len < 1e-4f ? 0f : trail / len;
                strip(mesh, x - vx * k * 0.5f, y - vy * k * 0.5f, z - vz * k * 0.5f, vx * k, vy * k, vz * k, s * 2.4f, KillParticles.SPARK, color);
            } else {
                int fxShape = shape == KillParticles.WISP ? 2 : shape == KillParticles.RING ? 3 : shape == KillParticles.SMOKE ? 7 : 0;
                float w = shape == KillParticles.WISP ? s * 1.1f : s * 1.6f, h = shape == KillParticles.WISP ? s * 2.0f : s * 1.6f;
                billboard(mesh, x, y, z, w, h, right, up, fxShape, color);
            }
        }
        SubmitNodeCollector collector = context.submitNodeCollector();
        if (solid.size > 0) collector.submitCustomGeometry(context.poseStack(), SOLID, solid);
        if (fx.vertices() > 0) collector.submitCustomGeometry(context.poseStack(), FX, fx);
        if (top.vertices() > 0) collector.submitCustomGeometry(context.poseStack(), TOP, top);
    }

    /** A ripple laid over the real ground: one quad per block column it touches, each at that column's height. */
    private void groundRing(GroundPatch ground, double x, double y, double z, float radius, double cx, double cy, double cz, int color) {
        int reach = Math.min(GroundPatch.RADIUS, (int) Math.ceil(radius + 1f));
        for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
            float surface = ground.top(dx, dz);
            if (Float.isNaN(surface) || fx.full()) continue;
            double ax = ground.centerX + dx, az = ground.centerZ + dz;
            double nearestX = Math.clamp(x, ax, ax + 1), nearestZ = Math.clamp(z, az, az + 1);
            if ((nearestX - x) * (nearestX - x) + (nearestZ - z) * (nearestZ - z) > (radius + 0.25) * (radius + 0.25)) continue;
            float px = (float) (ax - cx), pz = (float) (az - cz), py = (float) (surface + 0.03 - cy);
            float u0 = (float) ((ax - x) / radius), v0 = (float) ((az - z) / radius), step = 1f / radius;
            float base = GROUND_SHAPE * 10;
            fx.vertex(px, py, pz, base + u0, v0, color);
            fx.vertex(px, py, pz + 1, base + u0, v0 + step, color);
            fx.vertex(px + 1, py, pz + 1, base + u0 + step, v0 + step, color);
            fx.vertex(px + 1, py, pz, base + u0 + step, v0, color);
        }
    }

    private void billboard(WorldMesh mesh, float x, float y, float z, float w, float h, Vector3f right, Vector3f up, int shape, int color) {
        float u0 = shape * 10 - 1, u1 = shape * 10 + 1;
        mesh.vertex(x - right.x * w - up.x * h, y - right.y * w - up.y * h, z - right.z * w - up.z * h, u0, -1, color);
        mesh.vertex(x + right.x * w - up.x * h, y + right.y * w - up.y * h, z + right.z * w - up.z * h, u1, -1, color);
        mesh.vertex(x + right.x * w + up.x * h, y + right.y * w + up.y * h, z + right.z * w + up.z * h, u1, 1, color);
        mesh.vertex(x - right.x * w + up.x * h, y - right.y * w + up.y * h, z - right.z * w + up.z * h, u0, 1, color);
    }

    /** A ribbon from (x,y,z) along (dx,dy,dz), facing the camera, {@code width} wide. */
    private void strip(WorldMesh mesh, float x, float y, float z, float dx, float dy, float dz, float width, int shape, int color) {
        float sx = dy * z - dz * y, sy = dz * x - dx * z, sz = dx * y - dy * x;
        float len = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (len < 1e-6f) return;
        sx *= width / len; sy *= width / len; sz *= width / len;
        float u0 = shape * 10 - 1, u1 = shape * 10 + 1;
        mesh.vertex(x - sx, y - sy, z - sz, u0, -1, color);
        mesh.vertex(x + sx, y + sy, z + sz, u0, 1, color);
        mesh.vertex(x + dx + sx, y + dy + sy, z + dz + sz, u1, 1, color);
        mesh.vertex(x + dx - sx, y + dy - sy, z + dz - sz, u1, -1, color);
    }

    /** A tumbling cube (or flake when {@code thinness} < 1) shaded by face like a block. */
    private void cube(float x, float y, float z, float half, float thinness, KillParticles p, int i, int rgb, float alpha, int light) {
        if (solid.full(24)) return;
        rotation.identity().rotateAxis(p.spinAngle(i) + i, p.axisX(i), p.axisY(i), p.axisZ(i));
        float hx = half, hy = half * thinness, hz = half;
        float[][] normals = {{0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
        for (float[] n : normals) {
            // Four corners of this face in local space.
            float[][] corners = faceCorners(n, hx, hy, hz);
            rotation.transform(scratch.set(n[0], n[1], n[2]));
            float nx = scratch.x, ny = scratch.y, nz = scratch.z;
            for (float[] c : corners) {
                rotation.transform(scratch.set(c[0], c[1], c[2]));
                solid.vertex(x + scratch.x, y + scratch.y, z + scratch.z, rgb, light, nx, ny, nz);
            }
        }
    }

    private static float[][] faceCorners(float[] n, float hx, float hy, float hz) {
        if (n[1] != 0) { float yy = n[1] * hy; return n[1] > 0
                ? new float[][] {{-hx, yy, -hz}, {-hx, yy, hz}, {hx, yy, hz}, {hx, yy, -hz}}
                : new float[][] {{-hx, yy, -hz}, {hx, yy, -hz}, {hx, yy, hz}, {-hx, yy, hz}}; }
        if (n[0] != 0) { float xx = n[0] * hx; return n[0] > 0
                ? new float[][] {{xx, -hy, -hz}, {xx, hy, -hz}, {xx, hy, hz}, {xx, -hy, hz}}
                : new float[][] {{xx, -hy, -hz}, {xx, -hy, hz}, {xx, hy, hz}, {xx, hy, -hz}}; }
        float zz = n[2] * hz;
        return n[2] > 0
                ? new float[][] {{-hx, -hy, zz}, {hx, -hy, zz}, {hx, hy, zz}, {-hx, hy, zz}}
                : new float[][] {{-hx, -hy, zz}, {-hx, hy, zz}, {hx, hy, zz}, {hx, -hy, zz}};
    }

    /** Solid, lit geometry in the entity vertex layout (per-vertex light and normal). */
    private static final class SolidMesh implements SubmitNodeCollector.CustomGeometryRenderer {
        final float[] data;
        final int[] colors, lights;
        int size;

        SolidMesh(int vertices) { data = new float[vertices * 6]; colors = new int[vertices]; lights = new int[vertices]; }

        void clear() { size = 0; }
        boolean full(int more) { return size + more > colors.length; }

        void vertex(float x, float y, float z, int rgb, int light, float nx, float ny, float nz) {
            int o = size * 6;
            data[o] = x; data[o + 1] = y; data[o + 2] = z; data[o + 3] = nx; data[o + 4] = ny; data[o + 5] = nz;
            colors[size] = 0xFF000000 | rgb;
            lights[size++] = light;
        }

        @Override public void render(PoseStack.Pose pose, VertexConsumer out) {
            for (int i = 0, o = 0; i < size; i++, o += 6)
                out.addVertex(pose, data[o], data[o + 1], data[o + 2]).setColor(colors[i]).setUv(0.5f, 0.5f)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lights[i]).setNormal(pose, data[o + 3], data[o + 4], data[o + 5]);
        }
    }
}
