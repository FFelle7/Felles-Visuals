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
import dev.felle.visuals.weather.WeatherController;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Ambience for the other dimensions and for the overworld's day and night:
 * the Nether gets ash and rising embers, heat haze near lava and a colour grade per biome; the End gets
 * drifting void motes, slow light ribbons far off in the sky, a violet grade and sounds placed around you;
 * the overworld swaps daytime pollen for fireflies and night-time chirps after sunset.
 */
public final class DimensionAmbience {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(RIBBON_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(RIBBON_OIT);
    }

    private static final RenderPipeline RIBBON_PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/end_ribbon"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
        .withShaderDefine("RIBBON")
        .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
        .withCull(false)
        .build();
    private static final net.minecraft.client.renderer.oit.OitPipelineSet RIBBON_OIT = dev.felle.visuals.render.OitPipelines.build("fellesvisuals_end_ribbons",
        RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/light_pool"))
            .withShaderDefine("RIBBON")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), true, true);
    private static final RenderType RIBBONS = RenderType.create("fellesvisuals_end_ribbons",
        RenderSetup.builder(RIBBON_PIPELINE).setOitPipelines(RIBBON_OIT).createRenderSetup());
    private static final WorldMesh RIBBON_MESH = new WorldMesh(4 * 64, false); // 4 ribbons x 64 segments
    private static final int[] RIBBON_COLORS = {0x9A5CFF, 0x45E6D6, 0xFF6FD2, 0x6F8CFF};
    private static final int[] AURORA_COLORS = {0x3DFF9E, 0x2FE3C2, 0x8A6CFF, 0x52FF7A};

    // Smoothed presence of each place (0..1).
    private static float nether, end, night, heat, daylit;
    private static float wastes, crimson, warped, soul, basalt;
    private static int heatTicks, soundIn = 120;

    private DimensionAmbience() {}

    /** Portal travel keeps the connection alive and can omit the usual empty-world tick. */
    public static void resetLevel() {
        nether = end = night = heat = daylit = 0f;
        wastes = crimson = warped = soul = basalt = 0f;
        heatTicks = 0;
        soundIn = 120;
        BiomeAmbience.resetLevel();
        SurfaceAmbience.resetLevel();
        UnderwaterAmbience.resetLevel();
        AmbiencePost.resetLevelLook();
    }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        AmbiencePost.Look look = AmbiencePost.TARGET;
        UnderwaterAmbience.tick(client);
        SurfaceAmbience.tick(client);
        look.bloom = bloomAmount(client, s);
        if (level == null || client.player == null || !s.ambience) {
            nether = end = night = heat = 0f;
            look.strength = 0f; look.heat = 0f; look.wobble = 0f; look.glow = 0f;
            return;
        }
        BlockPos eye = BlockPos.containing(client.player.getEyePosition());
        boolean inNether = level.dimension() == Level.NETHER && s.ambienceNether;
        boolean inEnd = level.dimension() == Level.END && s.ambienceEnd;
        nether = approach(nether, inNether ? 1f : 0f, 0.03f);
        end = approach(end, inEnd ? 1f : 0f, 0.03f);
        var biome = level.getBiome(eye);
        wastes = approach(wastes, inNether && biome.is(Biomes.NETHER_WASTES) ? 1f : 0f, 0.02f);
        crimson = approach(crimson, inNether && biome.is(Biomes.CRIMSON_FOREST) ? 1f : 0f, 0.02f);
        warped = approach(warped, inNether && biome.is(Biomes.WARPED_FOREST) ? 1f : 0f, 0.02f);
        soul = approach(soul, inNether && biome.is(Biomes.SOUL_SAND_VALLEY) ? 1f : 0f, 0.02f);
        basalt = approach(basalt, inNether && biome.is(Biomes.BASALT_DELTAS) ? 1f : 0f, 0.02f);
        // Heat: how much lava is near (sampled twice a second), on top of the Nether's base warmth.
        if (inNether && s.ambienceHeat && ++heatTicks >= 10) { heatTicks = 0; heat = approach(heat, lavaNear(level, eye), 0.25f); }
        if (!inNether || !s.ambienceHeat) heat = approach(heat, 0f, 0.05f);
        float day = Math.clamp(1f - level.getSkyDarken() / 11f, 0f, 1f);
        boolean overworld = level.dimension() == Level.OVERWORLD && s.ambienceDayNight && level.canSeeSky(eye);
        night = approach(night, overworld ? 1f - day : 0f, 0.01f);
        updateLook(look, s, day);
        RandomSource random = level.getRandom();
        Vec3 at = client.player.getEyePosition();
        if (nether > 0.01f) netherParticles(level, random, at, s.ambienceIntensity);
        if (end > 0.01f) endParticles(level, random, at, s.ambienceIntensity);
        if (overworld) dayNightParticles(level, random, at, day, s.ambienceIntensity);
        if (s.ambienceSounds && --soundIn <= 0) {
            soundIn = 100 + random.nextInt(180);
            sounds(level, random, at, overworld, day);
        }
    }

    // ------------------------------------------------------------------ colour grade and heat

    private static void updateLook(AmbiencePost.Look look, SkySettings s, float day) {
        float grade = s.ambienceGrade;
        // Nether biomes: warm wastes, red crimson, cold teal warped, blue soul valley, grey basalt.
        float r = 1f, g = 1f, b = 1f, sat = 1f, contrast = 1f, vignette = 0f;
        float n = nether;
        if (n > 0.001f) {
            r += n * (wastes * 0.07f + crimson * 0.12f - warped * 0.08f - soul * 0.10f - basalt * 0.01f);
            g += n * (wastes * -0.03f - crimson * 0.08f + warped * 0.05f - soul * 0.02f - basalt * 0.02f);
            b += n * (wastes * -0.10f - crimson * 0.10f + warped * 0.07f + soul * 0.12f - basalt * 0.02f);
            sat += n * (wastes * 0.10f + crimson * 0.15f + warped * 0.10f - soul * 0.18f - basalt * 0.32f);
            contrast += n * (0.05f + basalt * 0.06f);
            vignette += n * 0.22f;
        }
        if (end > 0.001f) {
            r += end * -0.005f; g += end * -0.01f; b += end * 0.01f;
            sat -= end * 0.02f; vignette += end * 0.04f;
        }
        // The Deep Dark: barely cool, a soft vignette and a glow around the specks. No extra contrast: it
        // pivots at mid-grey and would crush what little you can see back to black.
        float deep = BiomeAmbience.deepDark();
        if (deep > 0.001f) {
            r += deep * -0.015f; b += deep * 0.012f;
            sat += deep * 0.02f; vignette += deep * 0.24f;
        }
        float liftR = 0f, liftG = 0f, liftB = 0f, mist = 0f, mistR = 0f, mistG = 0f, mistB = 0f;
        // Pale Garden. Day: a little muted green back and firmer trunks; night: a faint moonlit blue-grey lift.
        float pale = BiomeAmbience.paleGarden(), paleDay = pale * day, paleNight = pale * (1f - day);
        if (pale > 0.001f) {
            g += paleDay * 0.012f; b += paleDay * 0.004f;
            sat += paleDay * 0.08f - paleNight * 0.06f; contrast += paleDay * 0.07f; vignette += pale * 0.10f;
            r += paleNight * -0.02f; b += paleNight * 0.04f;
            liftR += paleNight * 0.026f; liftG += paleNight * 0.032f; liftB += paleNight * 0.046f;
            mist += pale * (0.09f * day + 0.07f * (1f - day));
            mistR += pale * (0.70f * day + 0.13f * (1f - day)); mistG += pale * (0.74f * day + 0.15f * (1f - day)); mistB += pale * (0.72f * day + 0.19f * (1f - day));
        }
        // Deserts by day: warm sunlight without orange, firmer contrast and slightly cooler shadows;
        // swamps: damp and a little muted, with a pale green mist lying low in the distance.
        float desert = SurfaceAmbience.desert(), swamp = SurfaceAmbience.swamp();
        if (desert > 0.001f) {
            r += desert * 0.045f; g += desert * 0.018f; b += desert * -0.035f;
            sat += desert * 0.03f; contrast += desert * 0.07f; vignette += desert * 0.06f;
            liftR += desert * -0.008f; liftB += desert * 0.012f;
        }
        if (swamp > 0.001f) {
            g += swamp * 0.02f; b += swamp * -0.015f;
            sat += swamp * -0.06f; vignette += swamp * 0.10f;
            float shade = 0.16f + 0.5f * day;
            mist += swamp * 0.08f;
            mistR += swamp * shade * 0.80f; mistG += swamp * shade * 0.88f; mistB += swamp * shade * 0.76f;
        }
        // Cherry groves: slightly warmer spring light.
        float cherry = SurfaceAmbience.cherry();
        if (cherry > 0.001f) {
            r += cherry * 0.02f; g += cherry * 0.004f; b += cherry * -0.012f;
            sat += cherry * 0.03f;
        }
        // Norrland nights: the faintest green-blue in the darks, as if the aurora lit the snow.
        float winter = SurfaceAmbience.winterNight();
        if (winter > 0.001f) {
            g += winter * 0.010f; b += winter * 0.014f;
            liftG += winter * 0.008f; liftB += winter * 0.009f;
        }
        // Mist colour is a weighted average of whoever asked for it.
        float mistWeight = pale + swamp;
        look.mist = mist * (1f - UnderwaterAmbience.amount());
        if (mistWeight > 0.001f) { look.mistR = mistR / mistWeight; look.mistG = mistG / mistWeight; look.mistB = mistB / mistWeight; }
        look.liftR = liftR; look.liftG = liftG; look.liftB = liftB;
        // Under water: cooler, greyer the deeper you go, a soft vignette and a very slow, faint sway.
        float water = UnderwaterAmbience.amount();
        if (water > 0.001f) {
            float deepness = UnderwaterAmbience.deepness();
            r += water * -0.05f; b += water * 0.04f;
            sat += water * (0.06f - 0.12f * deepness); vignette += water * (0.16f + 0.08f * deepness);
        }
        look.tintR = r; look.tintG = g; look.tintB = b;
        look.saturation = sat; look.contrast = contrast; look.vignette = vignette;
        float surface = Math.max(Math.max(desert, swamp) * 0.8f, Math.max(Math.max(pale, cherry * 0.7f), winter * 0.7f));
        look.strength = Math.max(Math.max(Math.max(Math.max(nether, end), deep), water), surface) * grade;
        // With bloom on, the Deep Dark's own speck halo steps back so the two do not stack.
        look.glow = deep * (s.bloom ? 0.45f : 0.9f);
        look.wobble = water * 0.0018f * s.underwaterWobble;
        float netherHeat = s.ambienceHeat ? nether * (0.0012f + heat * 0.0045f) * Math.min(1.5f, s.ambienceIntensity) : 0f;
        // Desert shimmer: midday only, a tiny offset confined to the distant horizon band (see ambience_post).
        float desertHeat = desert * day * day * 0.0009f * Math.min(1.5f, s.ambienceIntensity);
        look.heat = netherHeat + desertHeat;
        look.heatBand = look.heat > 0.00001f ? desertHeat / look.heat : 0f;
    }

    /** Bloom: full at night, underground and in the other dimensions; much softer in broad daylight. */
    private static float bloomAmount(Minecraft client, SkySettings s) {
        ClientLevel level = client.level;
        if (!s.bloom || level == null || client.player == null) return 0f;
        float lit = 0f;
        if (level.dimension() == Level.OVERWORLD) {
            float day = Math.clamp(1f - level.getSkyDarken() / 11f, 0f, 1f);
            lit = day * level.getBrightness(net.minecraft.world.level.LightLayer.SKY, BlockPos.containing(client.player.getEyePosition())) / 15f;
        }
        daylit = approach(daylit, lit, 0.02f);
        return s.bloomStrength * (1f - 0.65f * daylit);
    }

    private static float lavaNear(ClientLevel level, BlockPos eye) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int hits = 0, samples = 0;
        for (int dx = -12; dx <= 12; dx += 3)
            for (int dz = -12; dz <= 12; dz += 3)
                for (int dy = -10; dy <= 2; dy += 2) {
                    samples++;
                    var state = level.getBlockState(pos.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz));
                    if (state.is(Blocks.LAVA) || state.is(Blocks.MAGMA_BLOCK) || state.is(BlockTags.FIRE)) hits++;
                }
        return Math.min(1f, hits / (samples * 0.12f));
    }

    // ------------------------------------------------------------------ particles

    private static void netherParticles(ClientLevel level, RandomSource random, Vec3 eye, float intensity) {
        float amount = nether * intensity;
        // Ash everywhere; each biome adds its own spores.
        spawn(level, random, eye, ParticleTypes.ASH, amount * (1.5f + basalt * 3f), 14, 0.0, -0.01, 0.0);
        spawn(level, random, eye, ParticleTypes.WHITE_ASH, amount * basalt * 2f, 14, 0.0, -0.01, 0.0);
        spawn(level, random, eye, ParticleTypes.CRIMSON_SPORE, amount * crimson * 2f, 12, 0.0, 0.0, 0.0);
        spawn(level, random, eye, ParticleTypes.WARPED_SPORE, amount * warped * 2f, 12, 0.0, 0.0, 0.0);
        spawn(level, random, eye, ParticleTypes.SOUL, amount * soul * 0.08f, 10, 0.0, 0.02, 0.0);
        // Embers: tiny flames drifting up, many more near lava.
        float embers = amount * (0.15f + heat * 1.6f) * (1f - soul);
        int count = (int) embers + (random.nextFloat() < embers - (int) embers ? 1 : 0);
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * 20, y = eye.y - 6 + random.nextDouble() * 10, z = eye.z + (random.nextDouble() - 0.5) * 20;
            if (!level.getBlockState(BlockPos.containing(x, y, z)).isAir()) continue;
            level.addParticle(ParticleTypes.SMALL_FLAME, x, y, z, (random.nextDouble() - 0.5) * 0.02, 0.03 + random.nextDouble() * 0.05, (random.nextDouble() - 0.5) * 0.02);
        }
    }

    private static void endParticles(ClientLevel level, RandomSource random, Vec3 eye, float intensity) {
        float amount = end * intensity;
        // Void motes rise slowly out of the dark; a rare pale spark drifts by.
        spawn(level, random, eye, ParticleTypes.REVERSE_PORTAL, amount * 0.2f, 16, 0.0, 0.015, 0.0);
        spawn(level, random, eye, ParticleTypes.ASH, amount * 0.08f, 14, 0.0, 0.01, 0.0);
        spawn(level, random, eye, ParticleTypes.END_ROD, amount * 0.01f, 18, 0.0, 0.01, 0.0);
    }

    private static void dayNightParticles(ClientLevel level, RandomSource random, Vec3 eye, float day, float intensity) {
        // After sunset: fireflies over plants. In the day: pollen around flowers.
        // None over snow (bright points there compete with the aurora); the swamp keeps its own sparse few.
        float fireflies = night * 1.4f * intensity * (1f - SurfaceAmbience.snowy()) * (1f - 0.8f * SurfaceAmbience.swamp());
        int count = (int) fireflies + (random.nextFloat() < fireflies - (int) fireflies ? 1 : 0);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * 24, z = eye.z + (random.nextDouble() - 0.5) * 24;
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
            var below = level.getBlockState(pos.set((int) Math.floor(x), ground - 1, (int) Math.floor(z)));
            if (!below.is(BlockTags.DIRT) && !below.is(BlockTags.LEAVES)) continue;
            if (level.getBlockState(pos.set((int) Math.floor(x), ground, (int) Math.floor(z))).is(Blocks.SNOW)) continue;
            level.addParticle(ParticleTypes.FIREFLY, x, ground + 0.4 + random.nextDouble() * 2.2, z, 0, 0, 0);
        }
        float pollen = day * 0.6f * intensity;
        if (random.nextFloat() < pollen) {
            for (int attempt = 0; attempt < 4; attempt++) {
                int x = (int) Math.floor(eye.x + (random.nextDouble() - 0.5) * 16), z = (int) Math.floor(eye.z + (random.nextDouble() - 0.5) * 16);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (!level.getBlockState(pos.set(x, y, z)).is(BlockTags.FLOWERS)) continue;
                level.addParticle(ParticleTypes.SPORE_BLOSSOM_AIR, x + random.nextDouble(), y + 0.6 + random.nextDouble(), z + random.nextDouble(),
                        WeatherController.windX() * 0.02, 0.005, WeatherController.windZ() * 0.02);
                break;
            }
        }
    }

    private static void spawn(ClientLevel level, RandomSource random, Vec3 eye, ParticleOptions type, float perTick, int radius, double vx, double vy, double vz) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * radius * 2, y = eye.y + (random.nextDouble() - 0.5) * radius, z = eye.z + (random.nextDouble() - 0.5) * radius * 2;
            if (!level.getBlockState(BlockPos.containing(x, y, z)).isAir()) continue;
            level.addParticle(type, x, y, z, vx, vy, vz);
        }
    }

    // ------------------------------------------------------------------ sound

    private static void sounds(ClientLevel level, RandomSource random, Vec3 eye, boolean overworld, float day) {
        if (end > 0.5f) {
            // Spatial: low hums and far-off voices from somewhere around you.
            SoundEvent[] pool = {SoundEvents.ENDERMAN_AMBIENT};
            playAround(level, random, eye, pool[random.nextInt(pool.length)], 0.10f, 0.8f + random.nextFloat() * 0.2f, 20, 35);
        } else if (nether > 0.5f) {
            if (heat > 0.2f) playAround(level, random, eye, SoundEvents.LAVA_POP, 0.35f, 0.8f + random.nextFloat() * 0.3f, 6, 14);
        } else if (overworld && night > 0.5f) {
            // Night chirps: a quiet chorus from the grass around you.
            for (int i = 0; i < 1 + random.nextInt(3); i++)
                playAround(level, random, eye, SoundEvents.FIREFLY_BUSH_IDLE, 0.22f, 0.9f + random.nextFloat() * 0.3f, 6, 16);
        }
    }

    private static void playAround(ClientLevel level, RandomSource random, Vec3 eye, SoundEvent sound, float volume, float pitch, double min, double max) {
        double angle = random.nextDouble() * Math.PI * 2, distance = min + random.nextDouble() * (max - min);
        level.playLocalSound(eye.x + Math.cos(angle) * distance, eye.y + (random.nextDouble() - 0.3) * 6, eye.z + Math.sin(angle) * distance,
                sound, SoundSource.AMBIENT, volume, pitch, false);
    }

    // ------------------------------------------------------------------ End light ribbons

    /** Slow, soft curtains of light high in the End sky, far away and turning with time. */
    public static void render(LevelRenderContext context) {
        UnderwaterAmbience.render(context);
        SkySettings s = FellesVisualsClient.settings();
        // The same curtains serve as the End's ribbons and as northern lights over snowy biomes.
        float aurora = SurfaceAmbience.aurora();
        if (aurora < 0.01f || !s.ambience) return;
        boolean polar = true;
        int[] colors = polar ? AURORA_COLORS : RIBBON_COLORS;
        float presence = polar ? aurora : end;
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null) return;
        float time = (float) dev.felle.visuals.WorldEffectClock.seconds();
        RIBBON_MESH.clear();
        float radius = polar ? 130f : 110f;
        for (int r = 0; r < 4; r++) {
            float base = r * 1.7f + time * 0.012f * (r % 2 == 0 ? 1 : -1);
            float height = (polar ? 72f : 46f) + r * 8f, half = (polar ? 19f : 13f) + r * 2f;
            float alpha = (polar ? 0.52f : 0.55f) * presence * Math.min(1.2f, s.ambienceIntensity);
            int segments = 64;
            for (int i = 0; i < segments; i++) {
                float a0 = base + i * 0.024f, a1 = base + (i + 1) * 0.024f;
                float w0 = (float) Math.sin(a0 * 5 + time * 0.2 + r) * 5f, w1 = (float) Math.sin(a1 * 5 + time * 0.2 + r) * 5f;
                float x0 = (float) Math.cos(a0) * radius, z0 = (float) Math.sin(a0) * radius, x1 = (float) Math.cos(a1) * radius, z1 = (float) Math.sin(a1) * radius;
                float u0 = i * 0.66f, u1 = (i + 1) * 0.66f;
                // Fade in and out along the ribbon, so it has no hard ends.
                int c0 = Math.round(255 * alpha * (float) Math.sin(Math.PI * i / segments)) << 24 | colors[r];
                int c1 = Math.round(255 * alpha * (float) Math.sin(Math.PI * (i + 1) / segments)) << 24 | colors[r];
                RIBBON_MESH.vertex(x0, height + w0 - half, z0, u0, -1f, c0);
                RIBBON_MESH.vertex(x1, height + w1 - half, z1, u1, -1f, c1);
                RIBBON_MESH.vertex(x1, height + w1 + half, z1, u1, 1f, c1);
                RIBBON_MESH.vertex(x0, height + w0 + half, z0, u0, 1f, c0);
            }
        }
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RIBBONS, RIBBON_MESH);
    }

    private static float approach(float value, float target, float step) {
        return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
    }
}
