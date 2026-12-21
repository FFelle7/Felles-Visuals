package dev.felle.visuals.pvp;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.weather.WeatherController;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;

/**
 * Client-only arena materials on exposed supporting tops. Iron is the default substrate; players can
 * select any registered block type or every solid floor. Palette-filtered scans are bounded to loaded
 * chunks, and contiguous floor cells merge into strips.
 */
public final class IronArena {
    private static final ArenaFloorCache CACHE = new ArenaFloorCache();
    private static java.util.List<String> selectedIds = java.util.List.of();
    private static java.util.Set<Block> selectedBlocks = java.util.Set.of();
    /** Each material is its own compiled variant of core/iron_arena, picked by the style's define. */
    private static final java.util.Map<RenderPipeline, net.minecraft.client.renderer.oit.OitPipelineSet> OIT_SETS = new java.util.IdentityHashMap<>();
    private static final java.util.Map<ArenaStyle, RenderType> SURFACES = new java.util.EnumMap<>(ArenaStyle.class);
    /** The same material with mirrored players and mobs composited in; styles that reflect none draw their surface. */
    private static final java.util.Map<ArenaStyle, RenderType> REFLECTED = new java.util.EnumMap<>(ArenaStyle.class);
    static {
        for (ArenaStyle style : ArenaStyle.values()) {
            String id = style.name().toLowerCase(java.util.Locale.ROOT);
            String[] own = style.define == null ? new String[0] : new String[] {style.define};
            String[] entity = style.define == null ? new String[] {"ENTITY_REFLECTION"} : new String[] {"ENTITY_REFLECTION", style.define};
            RenderType surface = renderType("fellesvisuals_arena_" + id, pipeline("arena_" + id, own), own);
            SURFACES.put(style, surface);
            REFLECTED.put(style, style.reflectsEntities() ? renderType("fellesvisuals_entity_arena_" + id, pipeline("entity_arena_" + id, entity), entity) : surface);
        }
    }
    private static final RenderPipeline MIST_PIPELINE = pipeline("iron_arena_mist", "MIST");
    private static final RenderType SAKURA_MIST = renderType("fellesvisuals_sakura_mist", pipeline("sakura_mist", "MIST", "SAKURA"), "MIST", "SAKURA");
    private static final RenderType MIST = renderType("fellesvisuals_iron_arena_mist", MIST_PIPELINE, "MIST");
    private static final float[] MIST_LAYERS = {0.10f, 0.38f, 0.80f};

    private static final WorldMesh mistMesh = new WorldMesh(9000, false);
    private static float presence;

    private static void register(RenderType type) {
        if (type == null) return;
        RenderPipelines.registerOptional(type.pipeline());
        var oit = OIT_SETS.get(type.pipeline());
        if (oit != null) dev.felle.visuals.render.OitPipelines.register(oit);
    }

    public static void registerPipelines() {
        var s = FellesVisualsClient.settings();
        if (Boolean.getBoolean("fellesvisuals.eagerPipelines")) {
            SURFACES.values().forEach(IronArena::register);
            REFLECTED.values().forEach(IronArena::register);
            register(MIST);
            register(SAKURA_MIST);
            return;
        }
        if (!s.ironArena) return;
        ArenaStyle style = s.arenaStyle != null ? s.arenaStyle : ArenaStyle.DARK_WATER;
        RenderType surface = SURFACES.get(style);
        RenderType reflected = REFLECTED.get(style);
        register(surface);
        if (reflected != surface) register(reflected);
        register(MIST);
        if (style == ArenaStyle.SAKURA_WATER) register(SAKURA_MIST);
    }

    private IronArena() {}

    public static void resetLevel() {
        CACHE.reset();
        presence = 0f;
    }

    private static RenderPipeline pipeline(String name, String... defines) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/iron_arena");
        RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/" + name))
            .withVertexShader(shader)
            .withFragmentShader(shader)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
        if (!java.util.Arrays.asList(defines).contains("MIST")) {
            var group = BindGroupLayout.builder().withUniform("SkyEnvironment", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("GroundSettings", UniformType.COMBINED_IMAGE_SAMPLER);
            if (java.util.Arrays.asList(defines).contains("ENTITY_REFLECTION")) group.withUniform("EntityEnvironment", UniformType.COMBINED_IMAGE_SAMPLER);
            builder.withBindGroupLayout(group.build());
        }
        for (String define : defines) builder.withShaderDefine(define);
        return builder.build();
    }

    private static RenderType renderType(String name, RenderPipeline pipeline, String... defines) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/iron_arena");
        RenderPipeline.Builder oitBase = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(shader)
            .withFragmentShader(shader)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false);
        if (!java.util.Arrays.asList(defines).contains("MIST")) {
            var group = BindGroupLayout.builder().withUniform("SkyEnvironment", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("GroundSettings", UniformType.COMBINED_IMAGE_SAMPLER);
            if (java.util.Arrays.asList(defines).contains("ENTITY_REFLECTION")) group.withUniform("EntityEnvironment", UniformType.COMBINED_IMAGE_SAMPLER);
            oitBase.withBindGroupLayout(group.build());
        }
        for (String define : defines) oitBase.withShaderDefine(define);
        var oit = dev.felle.visuals.render.OitPipelines.build(name, oitBase, true, false);
        OIT_SETS.put(pipeline, oit);
        var setup = RenderSetup.builder(pipeline).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING).setOitPipelines(oit);
        if (!name.endsWith("_mist")) {
            setup.withTexture("GroundSettings", GroundMaterialTexture.ID);
            setup.withTexture("SkyEnvironment", PremiumSkyRenderer.ARENA_SKY_TEXTURE, () -> RenderSystem.getSamplerCache().getSampler(
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, false));
        }
        if (name.contains("entity_")) setup.withTexture("EntityEnvironment", EntityReflections.TEXTURE, () -> RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        return RenderType.create(name, setup.createRenderSetup());
    }

    /** 0..1: how much the player is standing in an arena; drives the closing fog. */
    public static float presence() { return presence; }
    public static boolean hasFloor() { return CACHE.hasFloor(); }
    /** Nearest cached plane to the camera, bounded to nearby exposed floor. */
    public static double reflectionPlane(double x, double y, double z) {
        double best = Double.POSITIVE_INFINITY, height = Double.NaN;
        int cx = net.minecraft.util.Mth.floor(x) >> 4, cz = net.minecraft.util.Mth.floor(z) >> 4;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            var chunk = CACHE.chunkAt(cx + dx, cz + dz);
            if (chunk == null) continue;
            for (var patch : chunk.patches) {
                var strip = patch.first();
                double nx = Math.clamp(x, strip.x0(), strip.x1()+1.0), nz = Math.clamp(z, strip.z(), patch.lastZ()+1.0);
                double dy = y - (strip.y()+1.0);
                if (dy < .05 || dy > 16) continue;
                double distance = (nx-x)*(nx-x)+(nz-z)*(nz-z)+dy*dy*.1;
                if (distance < best && distance < 1024) { best = distance; height = strip.y()+1.0015; }
            }
        }
        return height;
    }

    public static int scannedChunkCount() { return CACHE.scannedChunkCount(); }
    public static int loadedChunkCount() { return CACHE.loadedChunkCount(); }
    public static int cachedFloorCount() { return CACHE.cachedFloorCount(); }

    /** Whether a block is part of the arena floor (an iron block with an open top). Used for footstep ripples. */
    public static boolean isFloor(BlockPos pos) { return CACHE.isFloor(pos); }

    /** Client block packets invalidate only their cached chunk; the scan remains tick-budgeted. */
    public static void onBlockChanged(BlockPos pos) { CACHE.markDirty(pos); }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        if (!s.ironArena || level == null || client.player == null) {
            CACHE.deactivate(level); presence = 0f; return;
        }
        if (!s.arenaBlocks.equals(selectedIds)) {
            var targets = new java.util.HashSet<Block>();
            for (String id : s.arenaBlocks) {
                Identifier key = Identifier.tryParse(id);
                if (key != null && BuiltInRegistries.BLOCK.containsKey(key)) {
                    Block block = BuiltInRegistries.BLOCK.getValue(key);
                    if (block != null && block != Blocks.AIR) targets.add(block);
                }
            }
            selectedIds = java.util.List.copyOf(s.arenaBlocks);
            selectedBlocks = java.util.Set.copyOf(targets);
        }
        CACHE.tick(client, selectedBlocks, s.arenaAllBlocks);
        // Presence follows the share of nearby ground that is arena floor.
        BlockPos feet = client.player.blockPosition();
        int near = 0, total = 0;
        for (int dx = -4; dx <= 4; dx += 2)
            for (int dz = -4; dz <= 4; dz += 2) {
                total++;
                for (int dy = -3; dy <= 0; dy++)
                    if (isFloor(feet.offset(dx, dy, dz))) { near++; break; }
            }
        float presenceTarget = Math.min(1f, near / (float) total * 1.8f);
        presence += (presenceTarget - presence) * 0.06f;
    }

    public static void render(LevelRenderContext context) {
        SkySettings s = FellesVisualsClient.settings();
        if (!s.ironArena) return;
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null) return;
        var client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null) return;
        double camX = camera.pos.x, camY = camera.pos.y, camZ = camera.pos.z;
        // The level's rain channel includes snow. Only liquid precipitation disturbs the mirror.
        float rain = s.weather.snowy() ? 0f : Math.max(0f, level.getRainLevel(1f) - WeatherController.snowfall());
        if (s.premiumPrecipitation) rain *= Math.min(1f, s.rainAmount);
        int rainByte = s.arenaRipples ? Math.round(rain * 255) : 0, fogByte = Math.round((0.35f + 0.65f * s.arenaFog) * 255);
        mistMesh.clear();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        var collector = context.submitNodeCollector();
        RenderType material = SURFACES.get(s.arenaStyle);
        // Nothing is mirrored in open sky: players above it are not reflected.
        RenderType reflectedMaterial = REFLECTED.get(s.arenaStyle);
        int motion = Math.round(Math.clamp(s.arenaMotion, 0f, 1f) * 255);
        boolean prepared = false;
        for (var chunk : CACHE.floors()) {
            WorldMesh surfaceMesh = chunk.mesh;
            if (surfaceMesh == null || chunk.strips.length == 0 && chunk.sides.length == 0) continue;
            // Retain all loaded coverage; only skip GPU submissions outside the actual camera frustum.
            if (chunk.bounds != null && camera.cullFrustum != null && !camera.cullFrustum.isVisible(chunk.bounds)) continue;
            if (!prepared) {
                PremiumSkyRenderer.prepareArenaEnvironment();
                if (s.arenaStyle == ArenaStyle.GOLDEN_RINGS && client.player != null) {
                    var feet = client.player.getPosition(client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
                    GroundMaterialTexture.update(s, feet.x - camX, feet.y - camY, feet.z - camZ);
                } else GroundMaterialTexture.update(s, 0, 0, 0);
                prepared = true;
            }
            surfaceMesh.clear();
            WorldMesh reflectedMesh = chunk.reflectionMesh;
            if (reflectedMesh == null) continue;
            reflectedMesh.clear();
            for (var patch : chunk.patches) {
                var strip = patch.first();
                int y = strip.y(), z = strip.z(), x0 = strip.x0(), x1 = strip.x1(), light0 = strip.light0(), light1 = strip.light1();
                float top = (float) (y + 1.0015 - camY);
                int endZ = patch.lastZ() + 1;
                float ax = (float) (x0 - camX), bx = (float) (x1 + 1 - camX), az = (float) (z - camZ), bz = (float) (endZ - camZ);
                int c0 = color(light0, rainByte, fogByte, motion), c1 = color(light1, rainByte, fogByte, motion);
                WorldMesh out = s.arenaReflectEntities && Math.abs((y + 1.0015) - EntityReflections.plane()) < .01 ? reflectedMesh : surfaceMesh;
                out.vertex(ax, top, az, x0, z, c0);
                out.vertex(ax, top, bz, x0, endZ, c0);
                out.vertex(bx, top, bz, x1 + 1, endZ, c1);
                out.vertex(bx, top, az, x1 + 1, z, c1);
            }
            if (s.arenaFog > 0.01f && s.arenaStyle != ArenaStyle.OPEN_SKY && !mistMesh.full()) {
                for (var strip : chunk.strips) addMist(strip.x0(), strip.x1(), strip.y(), strip.z(), strip.light0(), strip.light1(),
                    rainByte, s.arenaFog, camX, camY, camZ, probe);
            }
            for (var side : chunk.sides) addSide(surfaceMesh, side, rainByte, fogByte, motion, camX, camY, camZ);
            if (surfaceMesh.vertices() > 0) collector.submitCustomGeometry(context.poseStack(), material, surfaceMesh);
            if (reflectedMesh.vertices() > 0) collector.submitCustomGeometry(context.poseStack(), reflectedMaterial, reflectedMesh);
        }
        if (mistMesh.vertices() > 0) collector.submitCustomGeometry(context.poseStack(), s.arenaStyle == ArenaStyle.SAKURA_WATER ? SAKURA_MIST : MIST, mistMesh);
    }

    /**
     * One run of exposed side faces, just outside the blocks. The pattern coordinates are (along the face, world y),
     * so the ground's pattern climbs the wall; the shader finds the face's normal from the quad's own slope.
     */
    private static void addSide(WorldMesh out, ArenaFloorCache.Side side, int rainByte, int fogByte, int motion,
                                double camX, double camY, double camZ) {
        final double lift = 0.0015;
        var face = side.face();
        boolean alongX = face.getAxis() == net.minecraft.core.Direction.Axis.Z;
        // The plane: x or z just outside the block on the face's side.
        double plane = alongX ? side.z() + (face.getStepZ() > 0 ? 1 + lift : -lift) : side.x() + (face.getStepX() > 0 ? 1 + lift : -lift);
        double a0 = alongX ? side.x() : side.z(), a1 = a0 + side.length();
        float y0 = (float) (side.y() - camY), y1 = (float) (side.y() + 1 - camY);
        int c0 = color(side.light0(), 0, fogByte, motion), c1 = color(side.light1(), 0, fogByte, motion);
        // Rain falls past walls: no rain rings on them.
        float v0 = side.y(), v1 = side.y() + 1;
        if (alongX) {
            float z = (float) (plane - camZ), xa = (float) (a0 - camX), xb = (float) (a1 - camX);
            out.vertex(xa, y0, z, (float) a0, v0, c0); out.vertex(xb, y0, z, (float) a1, v0, c1);
            out.vertex(xb, y1, z, (float) a1, v1, c1); out.vertex(xa, y1, z, (float) a0, v1, c0);
        } else {
            float x = (float) (plane - camX), za = (float) (a0 - camZ), zb = (float) (a1 - camZ);
            out.vertex(x, y0, za, (float) a0, v0, c0); out.vertex(x, y0, zb, (float) a1, v0, c1);
            out.vertex(x, y1, zb, (float) a1, v1, c1); out.vertex(x, y1, za, (float) a0, v1, c0);
        }
    }

    private static void addMist(int x0, int x1, int y, int z, int light0, int light1, int rain, float amount,
                                double camX, double camY, double camZ, BlockPos.MutableBlockPos probe) {
        float dx = (float) (x0 + (x1 - x0) * 0.5 - camX), dz = (float) (z + 0.5 - camZ);
        if (dx * dx + dz * dz > 54 * 54 || Math.abs(y + 1 - camY) > 6) return;
        // Mist drifts with the wind; uv shift is the integrated wind travel.
        float shiftX = (float) (WeatherController.windOffsetX() % 4096.0) * 0.6f, shiftZ = (float) (WeatherController.windOffsetZ() % 4096.0) * 0.6f;
        // Fade the bank out at the arena's edges (where the neighbouring row is not floor).
        boolean north = isFloor(probe.set(x0, y, z - 1)) || isFloor(probe.set(x1, y, z - 1));
        boolean south = isFloor(probe.set(x0, y, z + 1)) || isFloor(probe.set(x1, y, z + 1));
        for (int layer = 0; layer < MIST_LAYERS.length; layer++) {
            if (mistMesh.full()) return;
            float h = (float) (y + 1 + MIST_LAYERS[layer] - camY);
            int alpha = Math.round(amount * (layer == 0 ? 190 : layer == 1 ? 130 : 80));
            int an = north ? alpha : alpha / 4, as = south ? alpha : alpha / 4;
            float ax = (float) (x0 - camX), bx = (float) (x1 + 1 - camX), az = (float) (z - camZ), bz = (float) (z + 1 - camZ);
            float u0 = x0 - shiftX + layer * 17.3f, u1 = x1 + 1 - shiftX + layer * 17.3f, v0 = z - shiftZ - layer * 9.1f, v1 = v0 + 1;
            mistMesh.vertex(ax, h, az, u0, v0, color(light0, rain, 255, an));
            mistMesh.vertex(ax, h, bz, u0, v1, color(light0, rain, 255, as));
            mistMesh.vertex(bx, h, bz, u1, v1, color(light1, rain, 255, as));
            mistMesh.vertex(bx, h, az, u1, v0, color(light1, rain, 255, an));
        }
    }

    private static int color(int light, int rain, int fog, int alpha) {
        return alpha << 24 | light << 16 | rain << 8 | fog;
    }

    /** Standing in the arena: the fog closes in to a soft grey wall, like walking out over misty water. */
    public static void applyFog(net.minecraft.client.Camera camera, FogData fog) {
        SkySettings s = FellesVisualsClient.settings();
        if (fog == null || !s.ironArena || presence < 0.01f || camera.getFluidInCamera() != FogType.NONE) return;
        // Presence blends the fog in; the setting chooses how close it closes in (none at 0).
        float amount = presence * Math.min(1f, s.arenaFog * 4f);
        float end = 22f + (1f - s.arenaFog) * 130f;
        fog.environmentalStart = lerp(fog.environmentalStart, -4f, amount);
        fog.environmentalEnd = Math.min(fog.environmentalEnd, lerp(fog.environmentalEnd, end, amount));
        float lum = fog.color.x() * 0.3f + fog.color.y() * 0.59f + fog.color.z() * 0.11f;
        float grey = Math.max(s.arenaStyle == ArenaStyle.SAKURA_WATER ? 0.12f : 0.065f, lum * 0.92f);
        if (s.arenaStyle == ArenaStyle.SAKURA_WATER) {
            fog.color.set(lerp(fog.color.x(), grey * 1.17f, amount * 0.8f), lerp(fog.color.y(), grey * 1.02f, amount * 0.8f),
                lerp(fog.color.z(), grey * 1.12f, amount * 0.8f), fog.color.w());
            return;
        }
        fog.color.set(lerp(fog.color.x(), grey * 0.96f, amount * 0.8f), lerp(fog.color.y(), grey * 1.0f, amount * 0.8f),
                lerp(fog.color.z(), grey * 1.07f, amount * 0.8f), fog.color.w());
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
