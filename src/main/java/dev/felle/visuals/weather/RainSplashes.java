package dev.felle.visuals.weather;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.render.OitPipelines;
import dev.felle.visuals.world.WorldLight;
import dev.felle.visuals.world.WorldMesh;
import java.util.SplittableRandom;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

/**
 * Rain landing: small grey drops that spring up where it hits the ground and bounce off the heads and shoulders of
 * entities standing in it. {@link RainDroplets} holds the physics; this class decides where drops land, and draws them
 * as soft camera-facing dots. Off with "Rain splashes" in the weather page.
 */
public final class RainSplashes {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(PIPELINE);
        OitPipelines.register(OIT);
    }

    private static final int CAPACITY = 900;
    private static final RainDroplets DROPS = new RainDroplets(CAPACITY);
    private static final WorldMesh MESH = new WorldMesh(CAPACITY, false);
    private static final SplittableRandom RANDOM = new SplittableRandom();
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/rain_droplets"))
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/snowfall"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/rain_droplet"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).withCull(false).build();
    private static final OitPipelineSet OIT = OitPipelines.build("fellesvisuals_rain_droplets",
            RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                    .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/snowfall"))
                    .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/rain_droplet"))
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withCull(false), true, false);
    private static final RenderType MATERIAL = RenderType.create("fellesvisuals_rain_droplets",
            RenderSetup.builder(PIPELINE).setOitPipelines(OIT).createRenderSetup());
    /** Drops are drawn out to here; farther ones would be a pixel anyway. */
    private static final float RANGE = 22f;
    private static final int ENTITY_BUDGET = 24;
    private static final float ENTITY_RANGE = 14f;
    private static boolean failed;
    private static long lastNanos;
    private static Object lastLevel;
    private static final Vector3f RIGHT = new Vector3f(), UP = new Vector3f();

    private RainSplashes() {}

    /** Rain lands at (x, y, z): a few drops spring up. {@code light} is 0 to 1; dark places get dimmer drops. */
    public static void groundHit(double x, double y, double z, float light) {
        var s = FellesVisualsClient.settings();
        if (!s.rainSplashes || failed) return;
        RainDroplets.crown(DROPS, RANDOM, x, y, z, 3 + RANDOM.nextInt(3), color(light, 0.9f));
    }

    private static int color(float light, float alpha) {
        int grey = Math.round(Math.clamp(0.62f + 0.38f * light, 0f, 1f) * 235f);
        return ARGB.color(Math.round(Math.clamp(alpha, 0f, 1f) * 255f), grey, grey, Math.min(255, grey + 2));
    }

    /** Drops landing on entities; ground impacts come from the surface memory, which already knows the ground. */
    public static void tick(Minecraft client) {
        var s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        if (lastLevel != level) {
            lastLevel = level;
            DROPS.clear();
        }
        if (!s.rainSplashes || !s.rainOnEntities || failed || level == null || client.player == null || s.rainSplashAmount <= 0) return;
        float rain = level.getRainLevel(1f);
        if (rain < 0.05f || !level.canHaveWeather()) return;
        var camera = client.gameRenderer.mainCamera();
        var cam = camera.position();
        Entity viewer = client.getCameraEntity();
        boolean first = client.options.getCameraType().isFirstPerson();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int budget = ENTITY_BUDGET;
        for (Entity entity : level.entitiesForRendering()) {
            if (budget <= 0) break;
            if (!(entity instanceof LivingEntity living) || living.isSpectator() || living.isInvisible() || living.isUnderWater()
                    || living.isPassenger() || entity == viewer && first) continue;
            if (living.distanceToSqr(cam.x, cam.y, cam.z) > ENTITY_RANGE * ENTITY_RANGE) continue;
            AABB box = living.getBoundingBox();
            pos.set(Math.floor(living.getX()), Math.floor(box.maxY), Math.floor(living.getZ()));
            if (!level.canSeeSky(pos) || level.getPrecipitationAt(pos) != Biome.Precipitation.RAIN) continue;
            budget--;
            // About twenty-five splashes a second on a player's head and shoulders at full rain.
            double expected = box.getXsize() * box.getZsize() / 0.36 * 1.25 * rain * s.rainSplashAmount;
            int hits = (int) expected + (RANDOM.nextDouble() < expected - (int) expected ? 1 : 0);
            if (hits == 0) continue;
            float light = WorldLight.at(level, pos);
            for (int i = 0; i < hits; i++) {
                double x = box.minX + 0.1 + RANDOM.nextDouble() * Math.max(0.01, box.getXsize() - 0.2);
                double z = box.minZ + 0.1 + RANDOM.nextDouble() * Math.max(0.01, box.getZsize() - 0.2);
                RainDroplets.crown(DROPS, RANDOM, x, box.maxY, z, 2 + RANDOM.nextInt(2), color(light, 0.85f));
            }
        }
    }

    public static void render(LevelRenderContext context) {
        var s = FellesVisualsClient.settings();
        var client = Minecraft.getInstance();
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : (now - lastNanos) * 1e-9f;
        lastNanos = now;
        if (failed || !s.rainSplashes || client.level == null || client.player == null) {
            if (!s.rainSplashes) DROPS.clear();
            return;
        }
        var camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.orientation == null || camera.fogType != FogType.NONE) return;
        try {
            DROPS.step(dt);
            if (!DROPS.hasWork()) return;
            com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(PIPELINE);
            MESH.clear();
            camera.orientation.transform(1f, 0f, 0f, RIGHT);
            camera.orientation.transform(0f, 1f, 0f, UP);
            double cx = camera.pos.x, cy = camera.pos.y, cz = camera.pos.z;
            for (int i = 0; i < DROPS.capacity() && !MESH.full(); i++) {
                if (!DROPS.alive(i)) continue;
                float dx = (float) (DROPS.x(i) - cx), dy = (float) (DROPS.y(i) - cy), dz = (float) (DROPS.z(i) - cz);
                float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (distance > RANGE) continue;
                // Never thinner than about two pixels, however far.
                float half = Math.max(DROPS.size(i), distance * 0.0045f) * 0.5f;
                float alpha = DROPS.alpha(i) * Math.clamp((RANGE - distance) / 6f, 0f, 1f);
                int argb = ARGB.color(Math.round(ARGB.alpha(DROPS.color(i)) * alpha), DROPS.color(i));
                float rx = RIGHT.x * half, ry = RIGHT.y * half, rz = RIGHT.z * half;
                float ux = UP.x * half, uy = UP.y * half, uz = UP.z * half;
                MESH.vertex(dx - rx - ux, dy - ry - uy, dz - rz - uz, 0f, 0f, argb);
                MESH.vertex(dx - rx + ux, dy - ry + uy, dz - rz + uz, 0f, 1f, argb);
                MESH.vertex(dx + rx + ux, dy + ry + uy, dz + rz + uz, 1f, 1f, argb);
                MESH.vertex(dx + rx - ux, dy + ry - uy, dz + rz - uz, 1f, 0f, argb);
            }
            if (MESH.vertices() > 0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), MATERIAL, MESH);
        } catch (RuntimeException error) {
            failed = true;
            java.util.logging.Logger.getLogger("FellesVisuals").log(java.util.logging.Level.WARNING, "Rain splashes disabled after renderer error", error);
        }
    }
}
