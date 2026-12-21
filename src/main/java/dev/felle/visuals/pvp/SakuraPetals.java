package dev.felle.visuals.pvp;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.render.OitPipelines;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.weather.WeatherController;
import dev.felle.visuals.world.WorldLight;
import dev.felle.visuals.world.WorldMesh;
import java.util.Arrays;
import java.util.Random;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/** A small world-space pool of wind-carried petals, including petals briefly floating on the water. */
public final class SakuraPetals {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(PETALS.pipeline());
        OitPipelines.register(PETALS_OIT);
    }

    private static final int CAPACITY = PetalDensity.MAX_PETALS;
    private static final float RADIUS = 16f;
    private static final Random RANDOM = new Random(0x5A4C2A);
    private static final WorldMesh MESH = new WorldMesh(CAPACITY, false);
    private static final Vector3f RIGHT = new Vector3f(), UP = new Vector3f();
    private static final boolean[] alive = new boolean[CAPACITY];
    private static final double[] x = new double[CAPACITY], y = new double[CAPACITY], z = new double[CAPACITY];
    private static final double[] oldX = new double[CAPACITY], oldY = new double[CAPACITY], oldZ = new double[CAPACITY];
    private static final float[] phase = new float[CAPACITY], age = new float[CAPACITY], size = new float[CAPACITY], settled = new float[CAPACITY];
    /** Per petal: opacity (small ones are thinner), side-sway amplitude and how strongly a gust carries it. */
    private static final float[] opacity = new float[CAPACITY], sway = new float[CAPACITY], carry = new float[CAPACITY];
    private static final int[] colors = new int[CAPACITY];
    private static ClientLevel activeLevel;
    private static int count;
    private static float time;
    /** An occasional gentle gust that carries every petal the same way for a few seconds, so they travel together. */
    private static float gust, gustTarget, gustX, gustZ;
    private static int gustIn = 240, gustTicks;
    /** Petals in a cherry grove without the Sakura theme (biome ambience). */
    private static boolean groveMode;
    /**
     * Spin travelled so far, advanced each tick at the current motion setting. Spin was once time × motion,
     * so moving the motion slider (or a theme changing it) multiplied the whole elapsed time and every petal
     * snapped or whirled. Integrating keeps the spin continuous; only its speed changes.
     */
    private static double spin, spinRate;
    private static final OitPipelineSet PETALS_OIT = OitPipelines.build("fellesvisuals_sakura_petals",
        RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/sakura_petals"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/sakura_petals"))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), true, false);
    private static final RenderType PETALS = RenderType.create("fellesvisuals_sakura_petals",
        RenderSetup.builder(pipeline()).setOitPipelines(PETALS_OIT).createRenderSetup());

    private SakuraPetals() {}

    private static RenderPipeline pipeline() {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/sakura_petals");
        return RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sakura_petals"))
            .withVertexShader(shader).withFragmentShader(shader)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false).build();
    }

    /**
     * The Sakura theme is the master switch for themed petals: with it off (or at zero density) none fall from it,
     * arena included. Cherry groves (biome ambience) bring a sparse shower of their own.
     */
    private static boolean themed(SkySettings s) {
        if (!dev.felle.visuals.theme.AtmosphereThemes.sakura() || dev.felle.visuals.theme.AtmosphereThemes.density() <= 0f) return false;
        boolean sakuraArena = s.ironArena && s.arenaStyle == ArenaStyle.SAKURA_WATER;
        return !sakuraArena || (s.arenaPetalDensity > 0f);
    }

    private static boolean grove() { return dev.felle.visuals.ambience.SurfaceAmbience.cherry() > 0.02f; }

    private static boolean enabled(SkySettings s) { return themed(s) || grove(); }

    /** Useful to the isolated in-world smoke harness; never allocates particles into the vanilla pool. */
    public static int activeCount() { return count; }

    public static void reset() {
        Arrays.fill(alive, false);
        count = 0;
        time = 0f;
        spin = 0;
        activeLevel = null;
        MESH.clear();
    }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        boolean themed = themed(s);
        boolean overworld = level != null && level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
        boolean active = themed
            ? level != null && dev.felle.visuals.theme.ThemePetalPolicy.active(dev.felle.visuals.theme.AtmosphereThemes.sakura(), overworld, IronArena.presence() >= 0.1f)
            : overworld && grove();
        if (level == null || client.player == null || !active) {
            reset();
            return;
        }
        if (activeLevel != level) { reset(); activeLevel = level; }
        groveMode = !themed;
        int wanted = groveMode ? PetalDensity.count(0.4f * dev.felle.visuals.ambience.SurfaceAmbience.cherry())
            : PetalDensity.count(dev.felle.visuals.theme.AtmosphereThemes.sakura() ? dev.felle.visuals.theme.AtmosphereThemes.density() : s.arenaPetalDensity);
        int spawnBudget = Math.max(6, (wanted + 19) / 20), attempts = 0;
        time += 0.05f;
        spinRate = s.arenaMotion;
        spin += 0.05 * spinRate;
        float motion = 0.25f + 0.75f * s.arenaMotion;
        float windX = WeatherController.windX() * 0.38f + 0.16f;
        float windZ = WeatherController.windZ() * 0.38f + 0.06f;
        updateGust(windX, windZ);
        double centerX = client.player.getX(), centerZ = client.player.getZ();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        int spawned = 0;
        count = 0;
        for (int i = 0; i < CAPACITY; i++) {
            if (i >= wanted) { alive[i] = false; continue; }
            if (!alive[i]) {
                // Bounded attempts: small islands and roofs cannot create a costly search loop.
                if (spawned < spawnBudget && attempts < spawnBudget * 3) {
                    attempts++;
                    if (spawn(i, level, centerX, centerZ, probe)) spawned++;
                }
                if (!alive[i]) continue;
            }
            oldX[i] = x[i]; oldY[i] = y[i]; oldZ[i] = z[i];
            age[i] += 0.05f;
            float wobble = time * (0.65f + (i % 5) * 0.06f) + phase[i];
            float push = settled[i] > 0f ? 0f : gust * carry[i];
            if (settled[i] > 0f) {
                settled[i] += 0.05f;
                if (settled[i] > 4.5f) alive[i] = false;
            }
            // Flutter: each petal sways side to side at its own amplitude as it falls.
            x[i] += (windX + gustX * push + Math.sin(wobble) * sway[i]) * 0.05f * motion;
            z[i] += (windZ + gustZ * push + Math.cos(wobble * 0.73f) * sway[i] * 0.8f) * 0.05f * motion;
            if (settled[i] <= 0f) {
                y[i] -= (0.23f + 0.13f * (0.5f + 0.5f * Math.sin(wobble)) - 0.2f * push) * 0.05f * motion;
                int ground = floorY(level, x[i], z[i], probe);
                if (ground == Integer.MIN_VALUE || !level.canSeeSky(probe.set(x[i], y[i], z[i]))) alive[i] = false;
                else if (y[i] < ground + 0.035) { y[i] = ground + 0.035; settled[i] = 0.05f; }
                else if (level.getBlockState(probe.set(x[i], y[i], z[i])).isSolidRender()) alive[i] = false;
            }
            double dx = x[i] - centerX, dz = z[i] - centerZ;
            if (age[i] > 55f || dx * dx + dz * dz > (RADIUS + 4) * (RADIUS + 4)) alive[i] = false;
            if (alive[i]) count++;
        }
    }

    private static int floorY(ClientLevel level, double px, double pz, BlockPos.MutableBlockPos probe) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        if (!level.hasChunk(SectionPos.blockToSectionCoord(bx), SectionPos.blockToSectionCoord(bz))) return Integer.MIN_VALUE;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        return dev.felle.visuals.theme.ThemePetalPolicy.validFloor(dev.felle.visuals.theme.AtmosphereThemes.sakura() || groveMode, IronArena.isFloor(probe.set(bx, top - 1, bz))) ? top : Integer.MIN_VALUE;
    }

    /** Now and then a gentle gust rises along the wind (a little off it), carries the petals a few seconds and dies away. */
    private static void updateGust(float windX, float windZ) {
        if (--gustIn <= 0) {
            gustIn = 260 + RANDOM.nextInt(520);
            gustTicks = 40 + RANDOM.nextInt(50);
            gustTarget = 0.7f + RANDOM.nextFloat() * 0.6f;
            double angle = Math.atan2(windZ, windX) + (RANDOM.nextDouble() - 0.5) * 0.9;
            gustX = (float) Math.cos(angle); gustZ = (float) Math.sin(angle);
        }
        if (gustTicks > 0) gustTicks--; else gustTarget = 0f;
        gust += (gustTarget - gust) * 0.04f;
    }

    private static boolean spawn(int i, ClientLevel level, double centerX, double centerZ, BlockPos.MutableBlockPos probe) {
        for (int attempt = 0; attempt < 3; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double radius = Math.sqrt(RANDOM.nextDouble()) * RADIUS;
            double px = centerX + Math.cos(angle) * radius, pz = centerZ + Math.sin(angle) * radius;
            int ground = floorY(level, px, pz, probe);
            if (ground == Integer.MIN_VALUE || !level.canSeeSky(probe.set(px, ground + 0.1, pz))) continue;
            x[i] = oldX[i] = px; z[i] = oldZ[i] = pz;
            y[i] = oldY[i] = ground + 0.25 + RANDOM.nextDouble() * 11.5;
            if (level.getBlockState(probe.set(x[i], y[i], z[i])).isSolidRender()) continue;
            phase[i] = RANDOM.nextFloat() * (float) Math.PI * 2;
            // Mostly small petals with a few full-sized ones; the small ones are thinner and let more light through.
            float big = RANDOM.nextFloat();
            big *= big;
            size[i] = 0.026f + big * 0.064f;
            opacity[i] = 0.5f + 0.45f * big + RANDOM.nextFloat() * 0.05f;
            sway[i] = 0.08f + RANDOM.nextFloat() * 0.26f;
            carry[i] = 0.75f + RANDOM.nextFloat() * 0.5f;
            age[i] = 0f; settled[i] = 0f;
            float light = 0.35f + 0.65f * WorldLight.at(level, probe);
            // Blush, deeper rose or a pale lavender-white, without glowing independently of world lighting.
            float shade = RANDOM.nextFloat();
            int red, green, blue;
            if (shade < 0.6f) { red = 244 + RANDOM.nextInt(12); green = 168 + RANDOM.nextInt(38); blue = 190 + RANDOM.nextInt(30); }
            else if (shade < 0.85f) { red = 234 + RANDOM.nextInt(16); green = 134 + RANDOM.nextInt(26); blue = 168 + RANDOM.nextInt(26); }
            else { red = 238 + RANDOM.nextInt(14); green = 204 + RANDOM.nextInt(20); blue = 228 + RANDOM.nextInt(18); }
            colors[i] = Math.round(red * light) << 16 | Math.round(green * light) << 8 | Math.round(blue * light);
            alive[i] = true;
            return true;
        }
        return false;
    }

    public static void render(LevelRenderContext context) {
        SkySettings s = FellesVisualsClient.settings();
        if (!enabled(s) || count == 0 || Minecraft.getInstance().level != activeLevel) return;
        var camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.orientation == null || camera.fogType != FogType.NONE) return;
        camera.orientation.transform(RIGHT.set(1, 0, 0));
        camera.orientation.transform(UP.set(0, 1, 0));
        float partial = Math.clamp(camera.cameraEntityPartialTicks, 0f, 1f);
        double spinNow = spin + partial * 0.05 * spinRate;
        MESH.clear();
        for (int i = 0; i < CAPACITY; i++) {
            if (!alive[i]) continue;
            float px = (float) (oldX[i] + (x[i] - oldX[i]) * partial - camera.pos.x);
            float py = (float) (oldY[i] + (y[i] - oldY[i]) * partial - camera.pos.y);
            float pz = (float) (oldZ[i] + (z[i] - oldZ[i]) * partial - camera.pos.z);
            float distance = (float) Math.sqrt(px * px + py * py + pz * pz);
            float fade = Math.clamp(age[i] * 1.5f, 0f, 1f) * Math.clamp((20f - distance) / 3f, 0f, 1f);
            if (settled[i] > 0f) fade *= Math.clamp((4.5f - settled[i]) / 1.2f, 0f, 1f);
            float angle = (float) (phase[i] + spinNow * (0.32 + (i % 7) * 0.07));
            float c = (float) Math.cos(angle), sn = (float) Math.sin(angle);
            float width = size[i] * (0.35f + 0.65f * Math.abs((float) Math.sin(angle * 1.37f + phase[i])));
            float height = size[i] * 1.35f;
            float rx, ry, rz, ux, uy, uz;
            if (settled[i] > 0f) {
                rx = c * size[i]; ry = 0f; rz = sn * size[i];
                ux = -sn * height; uy = 0f; uz = c * height;
            } else {
                rx = (RIGHT.x * c + UP.x * sn) * width;
                ry = (RIGHT.y * c + UP.y * sn) * width;
                rz = (RIGHT.z * c + UP.z * sn) * width;
                ux = (UP.x * c - RIGHT.x * sn) * height;
                uy = (UP.y * c - RIGHT.y * sn) * height;
                uz = (UP.z * c - RIGHT.z * sn) * height;
            }
            int color = Math.round(fade * opacity[i] * 238) << 24 | colors[i];
            MESH.vertex(px-rx-ux, py-ry-uy, pz-rz-uz, 0, 0, color);
            MESH.vertex(px+rx-ux, py+ry-uy, pz+rz-uz, 1, 0, color);
            MESH.vertex(px+rx+ux, py+ry+uy, pz+rz+uz, 1, 1, color);
            MESH.vertex(px-rx+ux, py-ry+uy, pz-rz+uz, 0, 1, color);
        }
        if (MESH.vertices() > 0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), PETALS, MESH);
    }
}
