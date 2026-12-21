package dev.felle.visuals.ambience;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/**
 * Under water: the biome's own water colour, darkening with depth, at night and in sunless caves, and a little
 * murkier far down; a slow wobble and a cool grade on the picture; sun shafts slanting down from the surface;
 * marine snow and the odd rising bubble.
 */
public final class UnderwaterAmbience {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(SHAFT_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(SHAFT_OIT);
    }

    private static final RenderPipeline SHAFT_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/water_shaft"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
        .withShaderDefine("SHAFT")
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
        .withCull(false)
        .build();
    private static final net.minecraft.client.renderer.oit.OitPipelineSet SHAFT_OIT = dev.felle.visuals.render.OitPipelines.build("fellesvisuals_water_shafts",
        RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
            .withShaderDefine("SHAFT")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), true, true);
    private static final RenderType SHAFTS = RenderType.create("fellesvisuals_water_shafts",
        RenderSetup.builder(SHAFT_PIPELINE).setOitPipelines(SHAFT_OIT).createRenderSetup());
    // Better Water lights twice as many shafts when you dive.
    private static final int SHAFT_COUNT = 36;
    private static final WorldMesh SHAFT_MESH = new WorldMesh(SHAFT_COUNT, false);
    private static final int SHAFT_COLOR = 0xC8F2FF;
    // Shafts live in world space: column position, surface height, length, width, and when they began and end (seconds).
    private static final double[] shaftX = new double[SHAFT_COUNT], shaftZ = new double[SHAFT_COUNT];
    private static final float[] shaftTop = new float[SHAFT_COUNT], shaftLength = new float[SHAFT_COUNT], shaftWidth = new float[SHAFT_COUNT];
    private static final double[] shaftBorn = new double[SHAFT_COUNT];
    private static final float[] shaftLife = new float[SHAFT_COUNT];

    private static float amount, depth, light, sun;
    private static int surfaceY = Integer.MIN_VALUE;
    private static boolean open;
    private static float slantX, slantZ;

    private UnderwaterAmbience() {}

    static void resetLevel() {
        amount = depth = light = sun = slantX = slantZ = 0f;
        surfaceY = Integer.MIN_VALUE;
        open = false;
        java.util.Arrays.fill(shaftLife, 0f);
    }

    /** 0 on land, 1 fully under water. */
    public static float amount() { return amount; }

    /** Blocks of water above the eye (smoothed). */
    public static float depth() { return depth; }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        boolean under = level != null && client.player != null && s.ambience && s.ambienceUnderwater
            && client.player.isEyeInFluid(FluidTags.WATER);
        amount = approach(amount, under ? 1f : 0f, 0.08f);
        if (!under) {
            surfaceY = Integer.MIN_VALUE;
            return;
        }
        BlockPos eye = BlockPos.containing(client.player.getEyePosition());
        // Climb to the surface (or whatever caps the water) above you.
        BlockPos.MutableBlockPos pos = eye.mutable();
        int water = 0;
        while (water < 64 && level.getFluidState(pos).is(FluidTags.WATER)) { pos.move(0, 1, 0); water++; }
        surfaceY = pos.getY();
        open = level.getBlockState(pos).isAir() && level.canSeeSky(pos);
        float above = water - (float) (client.player.getEyePosition().y - eye.getY());
        depth = depth < 0.01f ? above : approach(depth, above, 0.6f);
        float day = Math.clamp(1f - level.getSkyDarken() / 11f, 0f, 1f);
        // Sun on the water: full by day, a moonlit trace at night, almost nothing in a sunless cave or under ice.
        sun = open ? day : 0f;
        light = approach(light, open ? 0.2f + 0.8f * day : 0.14f, 0.02f);
        float angle = (float) ((level.getOverworldClockTime() % 24000L) / 24000.0 * Math.PI * 2.0);
        slantX = -(float) Math.cos(angle) * 0.42f;
        slantZ = 0.12f;
        float intensity = Math.min(1.2f, s.ambienceIntensity);
        particles(level, level.getRandom(), client.player.getEyePosition(), intensity);
        if (open && sun > 0.05f) refreshShafts(level, client.player.getEyePosition());
    }

    /** Fog under water: vanilla's biome water colour and distance, made deeper, darker and murkier with depth and shade. */
    public static void applyFog(Camera camera, FogData fog) {
        if (fog == null || amount < 0.01f || camera.getFluidInCamera() != FogType.WATER) return;
        float deep = smooth(3f, 38f, depth);
        float dark = (1f - 0.62f * deep) * light;
        float k = amount;
        fog.color.set(fog.color.x() * lerp(1f, dark * 0.85f, k), fog.color.y() * lerp(1f, dark * 0.95f, k),
            fog.color.z() * lerp(1f, dark, k), fog.color.w());
        float clarity = (1f - 0.35f * deep) * (open ? 1f : 0.7f) * (0.82f + 0.18f * light);
        // Clear, bright cyan water near the surface, fading to deep blue far down.
        float shallow = (1f - deep) * light * k * 0.6f;
        fog.color.set(lerp(fog.color.x(), 0.10f * light, shallow), lerp(fog.color.y(), 0.52f * light, shallow),
            lerp(fog.color.z(), 0.66f * light, shallow), fog.color.w());
        clarity *= 1.6f;
        fog.environmentalEnd *= lerp(1f, clarity, k);
    }

    /** 0 near the surface, 1 far down. */
    public static float deepness() { return smooth(3f, 38f, depth); }

    // ------------------------------------------------------------------ particles

    private static void particles(ClientLevel level, RandomSource random, Vec3 eye, float intensity) {
        intensity *= 1.7f;
        // Marine snow: pale flecks sinking slowly all around.
        spawnInWater(level, random, eye, 3f * intensity, 10, false);
        // Now and then a bubble wobbles up from below.
        spawnInWater(level, random, eye, 0.35f * intensity, 8, true);
    }

    private static void spawnInWater(ClientLevel level, RandomSource random, Vec3 eye, float perTick, int radius, boolean bubble) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * radius * 2, z = eye.z + (random.nextDouble() - 0.5) * radius * 2;
            double y = eye.y + (bubble ? -random.nextDouble() * radius : (random.nextDouble() - 0.5) * radius);
            if (!level.getFluidState(pos.set(x, y, z)).is(FluidTags.WATER)) continue;
            if (bubble) level.addParticle(ParticleTypes.BUBBLE, x, y, z, 0, 0.04 + random.nextDouble() * 0.04, 0);
            else level.addParticle(ParticleTypes.WHITE_ASH, x, y, z, 0, -0.004, 0);
        }
    }

    // ------------------------------------------------------------------ sun shafts

    private static void refreshShafts(ClientLevel level, Vec3 eye) {
        double now = dev.felle.visuals.WorldEffectClock.seconds();
        RandomSource random = level.getRandom();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < SHAFT_COUNT; i++) {
            double dx = shaftX[i] - eye.x, dz = shaftZ[i] - eye.z;
            boolean alive = shaftLife[i] > 0 && now < shaftBorn[i] + shaftLife[i] && dx * dx + dz * dz < 26 * 26 && Math.abs(shaftTop[i] - surfaceY) < 2;
            if (alive) continue;
            // A new shaft somewhere around you, only where open water meets the sky.
            double x = eye.x + (random.nextDouble() - 0.5) * 36, z = eye.z + (random.nextDouble() - 0.5) * 36;
            pos.set(x, surfaceY - 1, z);
            if (!level.getFluidState(pos).is(FluidTags.WATER) || !level.getBlockState(pos.move(0, 1, 0)).isAir() || !level.canSeeSky(pos)) {
                shaftLife[i] = 0f;
                continue;
            }
            shaftX[i] = x;
            shaftZ[i] = z;
            shaftTop[i] = surfaceY - 0.2f;
            shaftLength[i] = 10f + random.nextFloat() * 14f;
            shaftWidth[i] = 0.45f + random.nextFloat() * 0.9f;
            shaftBorn[i] = now + random.nextFloat() * 1.5f;
            shaftLife[i] = 4f + random.nextFloat() * 6f;
        }
    }

    public static void render(LevelRenderContext context) {
        if (amount < 0.01f || !open || sun < 0.05f || surfaceY == Integer.MIN_VALUE) return;
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.fogType != FogType.WATER) return;
        double now = dev.felle.visuals.WorldEffectClock.seconds();
        float strength = 0.34f * 1.35f * amount * sun * Math.min(1.2f, FellesVisualsClient.settings().ambienceIntensity);
        SHAFT_MESH.clear();
        for (int i = 0; i < SHAFT_COUNT; i++) {
            float age = (float) (now - shaftBorn[i]);
            if (shaftLife[i] <= 0f || age < 0f || age > shaftLife[i]) continue;
            float fade = (float) Math.sin(Math.PI * age / shaftLife[i]);
            float sway = (float) Math.sin(now * 0.45f + i * 1.7f) * 0.35f;
            float tx = (float) (shaftX[i] - camera.pos.x), ty = (float) (shaftTop[i] - camera.pos.y), tz = (float) (shaftZ[i] - camera.pos.z);
            float len = shaftLength[i];
            float bx = tx + (slantX + sway * 0.1f) * len, by = ty - len, bz = tz + (slantZ + sway * 0.05f) * len;
            // Face the camera around the shaft's own axis.
            float ax = bx - tx, ay = by - ty, az = bz - tz;
            float mx = (tx + bx) * 0.5f, my = (ty + by) * 0.5f, mz = (tz + bz) * 0.5f;
            float sx = ay * mz - az * my, sy = az * mx - ax * mz, sz = ax * my - ay * mx;
            float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl < 1e-4f) continue;
            sx /= sl; sy /= sl; sz /= sl;
            float top = shaftWidth[i], bottom = shaftWidth[i] * 1.7f;
            int color = Math.round(255 * Math.min(1f, strength * fade)) << 24 | SHAFT_COLOR;
            SHAFT_MESH.vertex(tx - sx * top, ty - sy * top, tz - sz * top, -1f, 0f, color);
            SHAFT_MESH.vertex(tx + sx * top, ty + sy * top, tz + sz * top, 1f, 0f, color);
            SHAFT_MESH.vertex(bx + sx * bottom, by + sy * bottom, bz + sz * bottom, 1f, 1f, color);
            SHAFT_MESH.vertex(bx - sx * bottom, by - sy * bottom, bz - sz * bottom, -1f, 1f, color);
        }
        if (SHAFT_MESH.vertices() > 0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), SHAFTS, SHAFT_MESH);
    }

    private static float smooth(float from, float to, float value) {
        float t = Math.clamp((value - from) / (to - from), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float approach(float value, float target, float step) {
        return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
    }
}
