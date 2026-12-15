package dev.felle.visuals.ambience;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.weather.WeatherController;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/**
 * Open-air biome ambience in the overworld: heat shimmer and a warm grade over deserts and badlands by day;
 * low mist and swarms of fireflies over swamps and mangroves at night; cherry petals drifting on the wind;
 * northern lights over snowy biomes on clear nights.
 */
public final class SurfaceAmbience {
    private static float desert, swamp, cherry, polar, day, snow, winterNight;
    private static final int SAND = 0xD9C08E;

    private SurfaceAmbience() {}

    static void resetLevel() {
        desert = swamp = cherry = polar = day = snow = winterNight = 0f;
    }

    /** Cherry grove presence, 0..1. */
    public static float cherry() { return cherry; }

    /** Snowy ground around you (snowy biome or the Norrland style), 0..1. */
    public static float snowy() { return snow; }

    /** Night under the Norrland (WINTER) sky style, 0..1. */
    public static float winterNight() { return winterNight; }

    /** Desert or badlands heat, 0..1 (sunny, open sky). */
    public static float desert() { return desert; }

    /** Swamp or mangrove presence, 0..1. */
    public static float swamp() { return swamp; }

    /** Northern lights over snowy biomes on clear nights, 0..1. */
    public static float aurora() { return polar; }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        boolean on = level != null && client.player != null && s.ambience && level.dimension() == Level.OVERWORLD;
        BlockPos eye = on ? BlockPos.containing(client.player.getEyePosition()) : BlockPos.ZERO;
        boolean open = on && level.canSeeSky(eye) && !client.player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER);
        Holder<Biome> biome = on ? level.getBiome(eye) : null;
        day = on ? Math.clamp(1f - level.getSkyDarken() / 11f, 0f, 1f) : 0f;
        float clear = on ? 1f - level.getRainLevel(1f) : 0f;
        boolean surface = open && s.ambienceSurface;
        boolean dry = surface && (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS));
        boolean wet = surface && (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP));
        boolean petals = surface && biome.is(Biomes.CHERRY_GROVE);
        boolean snowy = open && s.ambienceAurora && (isSnowy(biome) || s.style == SkyStyle.WINTER) && s.style != SkyStyle.AURORA;
        desert = approach(desert, dry ? day * clear : 0f, 0.01f);
        swamp = approach(swamp, wet ? 1f : 0f, 0.01f);
        cherry = approach(cherry, petals ? 1f : 0f, 0.02f);
        // Lights only when it is properly dark and clear.
        float dark = Math.clamp((0.35f - day) / 0.3f, 0f, 1f);
        polar = approach(polar, snowy ? dark * clear : 0f, 0.004f);
        snow = approach(snow, on && (isSnowy(biome) || s.style == SkyStyle.WINTER) ? 1f : 0f, 0.01f);
        winterNight = approach(winterNight, open && s.style == SkyStyle.WINTER ? dark : 0f, 0.005f);
        if (!on) return;
        RandomSource random = level.getRandom();
        Vec3 at = client.player.getEyePosition();
        float intensity = s.ambienceIntensity;
        // A sparse few at dusk and after dark; dense swarms cost frames and read as noise.
        if (swamp > 0.01f) swampFireflies(level, random, at, swamp * (1f - day) * 0.45f * intensity);
        // Most grove petals come from SakuraPetals (varied sizes and shades); a few vanilla ones add depth.
        if (cherry > 0.01f) petals(level, random, at, cherry * 0.5f * intensity);
        if (desert > 0.01f) sand(level, random, at, desert * 0.7f * intensity);
    }

    private static boolean isSnowy(Holder<Biome> biome) {
        return biome != null && (biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.SNOWY_TAIGA)
            || biome.is(Biomes.FROZEN_PEAKS) || biome.is(Biomes.JAGGED_PEAKS) || biome.is(Biomes.SNOWY_SLOPES) || biome.is(Biomes.GROVE)
            || biome.is(Biomes.FROZEN_RIVER) || biome.is(Biomes.SNOWY_BEACH) || biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN));
    }

    /** Swamp mist (light, distant, restrained green), desert sand haze and the cherry grove's pink-lavender distance. */
    public static void applyFog(Camera camera, FogData fog) {
        if (fog == null || camera.getFluidInCamera() != FogType.NONE) return;
        float intensity = Math.min(1f, FellesVisualsClient.settings().ambienceIntensity);
        if (swamp > 0.01f) {
            // Clear near you, thickening with distance; a touch brighter than the dark around it at night,
            // so it reads as moonlit mist rather than more darkness.
            float w = swamp * intensity;
            blend(fog, 6f, 64f + 56f * day, 0.15f + 0.47f * day, 0.80f, 0.88f, 0.76f, w, 0.55f);
        }
        if (desert > 0.01f) {
            // Warm, sandy haze over distant dunes; the near ground stays crisp.
            float w = desert * intensity;
            blend(fog, 40f, 200f, 0.86f, 0.90f, 0.82f, 0.66f, w * 0.7f, 0.45f);
        }
        if (cherry > 0.01f) {
            float w = cherry * intensity;
            blend(fog, 32f, 220f, 0.40f + 0.48f * day, 0.97f, 0.88f, 0.98f, w * 0.5f, 0.30f);
        }
    }

    /** Pulls the fog toward a distance and a colour: shade times an rgb tint, mixed in by weight times colour amount. */
    private static void blend(FogData fog, float start, float end, float shade, float r, float g, float b, float w, float colorAmount) {
        fog.environmentalStart = lerp(fog.environmentalStart, start, w);
        fog.environmentalEnd = Math.min(fog.environmentalEnd, lerp(fog.environmentalEnd, end, w));
        float c = w * colorAmount;
        fog.color.set(lerp(fog.color.x(), shade * r, c), lerp(fog.color.y(), shade * g, c), lerp(fog.color.z(), shade * b, c), fog.color.w());
    }

    // ------------------------------------------------------------------ particles

    private static void swampFireflies(ClientLevel level, RandomSource random, Vec3 eye, float perTick) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * 28, z = eye.z + (random.nextDouble() - 0.5) * 28;
            // Over mud, roots and open water alike.
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
            if (Math.abs(ground - eye.y) > 12) continue;
            level.addParticle(ParticleTypes.FIREFLY, x, ground + 0.3 + random.nextDouble() * 2.6, z, 0, 0, 0);
        }
    }

    private static void petals(ClientLevel level, RandomSource random, Vec3 eye, float perTick) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        float windX = WeatherController.windX() * 0.04f, windZ = WeatherController.windZ() * 0.04f;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * 24, y = eye.y + 2 + random.nextDouble() * 8, z = eye.z + (random.nextDouble() - 0.5) * 24;
            if (!level.getBlockState(pos.set(x, y, z)).isAir()) continue;
            level.addParticle(ParticleTypes.CHERRY_LEAVES, x, y, z, windX, -0.01, windZ);
        }
    }

    /** Sparse fine sand skimming low over the ground on the wind. No storm: a grain or two at a time. */
    private static void sand(ClientLevel level, RandomSource random, Vec3 eye, float perTick) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        double windX = WeatherController.windX() * 0.6 + 0.08, windZ = WeatherController.windZ() * 0.6 + 0.03;
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * 20, z = eye.z + (random.nextDouble() - 0.5) * 20;
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
            if (Math.abs(ground - eye.y) > 8) continue;
            level.addParticle(new DustParticleOptions(SAND, 0.45f + random.nextFloat() * 0.35f), x, ground + 0.1 + random.nextDouble() * 0.9, z,
                windX, 0.0, windZ);
        }
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float approach(float value, float target, float step) {
        return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
    }
}
