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
import dev.felle.visuals.world.WorldLight;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

/**
 * Heavy ambience for the Deep Dark, the Pale Garden and caves: biome fog that closes in, rolling mist banks
 * over the real floor, drifting spores and ash, and quiet sounds. Each biome fades in over a few seconds.
 */
public final class BiomeAmbience {
    private static int sampleTicks, heartbeatIn = 200, heartbeatsLeft, soundIn = 100;
    private static float paleShare;
    // Smoothed biome weights (0..1) and the cave flavour.
    private static float deepDark, paleGarden, cave, lush, dripstone, breath, darkness;

    private BiomeAmbience() {}

    static void resetLevel() {
        sampleTicks = heartbeatsLeft = 0;
        heartbeatIn = 200;
        soundIn = 100;
        paleShare = deepDark = paleGarden = cave = lush = dripstone = breath = darkness = 0f;
    }

    public static float deepDark() { return deepDark; }
    public static float paleGarden() { return paleGarden; }
    public static float cave() { return cave; }

    /** How much the sky should disappear into the fog (underground and in thick biome fog). */
    public static float skyFog() { return Math.max(Math.max(deepDark, cave), paleGarden * 0.85f); }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        if (!s.ambience || level == null || client.player == null) {
            resetLevel();
            return;
        }
        BlockPos eye = BlockPos.containing(client.player.getEyePosition());
        var biome = level.getBiome(eye);
        boolean inDeepDark = biome.is(Biomes.DEEP_DARK);
        boolean inLush = biome.is(Biomes.LUSH_CAVES), inDrip = biome.is(Biomes.DRIPSTONE_CAVES);
        // Any cave: a cave biome, or no sky above you well below sea level.
        boolean underground = inLush || inDrip || (!level.canSeeSky(eye) && eye.getY() < level.getSeaLevel() - 6);
        if (++sampleTicks >= 10) {
            sampleTicks = 0;
            paleShare = s.ambiencePaleGarden ? paleShare(level, eye) : 0f;
        }
        float rate = 0.02f;
        deepDark = approach(deepDark, inDeepDark && s.ambienceDeepDark ? 1f : 0f, rate);
        // Fog thickens as more of your surroundings are Pale Garden: no hard line at the border.
        paleGarden = approach(paleGarden, Math.min(1f, paleShare / 0.55f), 0.012f);
        cave = approach(cave, underground && !inDeepDark && s.ambienceCaves ? 1f : 0f, rate);
        lush = approach(lush, inLush ? 1f : 0f, rate);
        dripstone = approach(dripstone, inDrip ? 1f : 0f, rate);
        breath += 0.05f;
        darkness = approach(darkness, client.player.hasEffect(MobEffects.DARKNESS) ? 1f : 0f, 0.02f);
        if (deepDark + paleGarden + cave < 0.01f) return;
        spawnParticles(client, level, s.ambienceIntensity);
        if (s.ambienceSounds) playSounds(client, level, s.ambienceIntensity);
    }

    /** Share (0..1) of a 9x9 sample grid, 10 blocks apart, around you that is Pale Garden; nearer samples count more. */
    private static float paleShare(ClientLevel level, BlockPos eye) {
        float hit = 0, total = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = -4; dz <= 4; dz++)
            for (int dx = -4; dx <= 4; dx++) {
                float w = 1f / (1f + (dx * dx + dz * dz) * 0.15f);
                total += w;
                if (level.getBiome(pos.set(eye.getX() + dx * 10, eye.getY(), eye.getZ() + dz * 10)).is(Biomes.PALE_GARDEN)) hit += w;
            }
        return hit / total;
    }

    // ------------------------------------------------------------------ fog

    /** Called after vanilla (and weather) fog: each biome pulls the fog toward its own distance and colour. */
    public static void applyFog(Camera camera, FogData fog) {
        SkySettings s = FellesVisualsClient.settings();
        if (fog == null || !s.ambience || camera.getFluidInCamera() != FogType.NONE) return;
        float intensity = s.ambienceIntensity;
        float lum = fog.color.x() * 0.3f + fog.color.y() * 0.59f + fog.color.z() * 0.11f;
        if (paleGarden > 0.001f) {
            // Pale by day, deep grey-blue by night (follows the sky, rain included).
            var level = Minecraft.getInstance().level;
            float day = level == null ? 1f : Math.clamp(1f - level.getSkyDarken() / 11f, 0f, 1f);
            day = day * day * (3 - 2 * day);
            // Day: a muted green-grey that is clear near you and densest in the distance, so trunks stay dark.
            // Night: a faint moonlit blue-grey, not black, so near trees still read and far ones fade out slowly.
            float r = 0.11f + (0.70f - 0.11f) * day, g = 0.13f + (0.74f - 0.13f) * day, b = 0.17f + (0.73f - 0.17f) * day;
            float w = paleGarden * Math.min(1f, intensity);
            float end = 42f + 14f * day + 40f * (1f - Math.min(1f, intensity));
            blend(fog, 3f + 2f * day, end, r, g, b, w, 0.85f);
        }
        if (cave > 0.001f) {
            // Coloured, close fog: cold blue in plain caves, green in lush caves, amber dust in dripstone.
            float w = cave * Math.min(1f, intensity);
            float plain = Math.max(0f, 1f - lush - dripstone);
            float r = plain * 0.025f + lush * 0.035f + dripstone * 0.11f;
            float g = plain * 0.04f + lush * 0.11f + dripstone * 0.075f;
            float b = plain * 0.07f + lush * 0.055f + dripstone * 0.04f;
            blend(fog, -2f, 40f - 12f * Math.min(1f, intensity), r, g, b, w, 0.95f);
        }
        if (deepDark > 0.001f) {
            // A slow breath, only while the Darkness effect is on you: the dark gathers and loosens.
            float pulse = ((float) Math.sin(breath * 0.35f) * 0.5f + 0.5f) * darkness;
            // Near-black with only a trace of teal: the space stays dark close by, and pillars and ledges
            // emerge gradually out of the distance instead of a uniform teal wall.
            float end = 56f - 8f * pulse + 40f * (1f - Math.min(1f, intensity));
            blend(fog, 2f, end, 0.010f, 0.040f + 0.006f * pulse, 0.050f + 0.008f * pulse, deepDark * Math.min(1f, intensity), 1f);
        }
    }

    private static void blend(FogData fog, float start, float end, float r, float g, float b, float w, float colorAmount) {
        fog.environmentalStart = lerp(fog.environmentalStart, start, w);
        fog.environmentalEnd = Math.min(fog.environmentalEnd, lerp(fog.environmentalEnd, end, w));
        float c = w * colorAmount;
        fog.color.set(lerp(fog.color.x(), r, c), lerp(fog.color.y(), g, c), lerp(fog.color.z(), b, c), fog.color.w());
    }

    // ------------------------------------------------------------------ particles and sound

    private static void spawnParticles(Minecraft client, ClientLevel level, float intensity) {
        RandomSource random = level.getRandom();
        Vec3 eye = client.player.getEyePosition();
        float windX = WeatherController.windX() * 0.03f, windZ = WeatherController.windZ() * 0.03f;
        spawn(level, random, eye, ParticleTypes.WHITE_ASH, paleGarden * 3f * intensity, 14, windX, windZ);
        spawn(level, random, eye, ParticleTypes.PALE_OAK_LEAVES, paleGarden * 0.25f * intensity, 12, windX, windZ);
        // A few faint motes in the dark, slow dust, and the occasional sculk soul.
        spawn(level, random, eye, ParticleTypes.GLOW, deepDark * 0.9f * intensity, 16, 0, 0);
        spawn(level, random, eye, ParticleTypes.ASH, deepDark * 1.0f * intensity, 12, 0, 0);
        spawn(level, random, eye, ParticleTypes.SCULK_SOUL, deepDark * 0.06f * intensity, 10, 0, 0);
        spawn(level, random, eye, ParticleTypes.WHITE_ASH, cave * (1f - lush) * 1.5f * intensity, 10, 0, 0);
        spawn(level, random, eye, ParticleTypes.SPORE_BLOSSOM_AIR, lush * 2f * intensity, 10, 0, 0);
    }

    private static void spawn(ClientLevel level, RandomSource random, Vec3 eye, SimpleParticleType type, float perTick, int radius, float vx, float vz) {
        int count = (int) perTick + (random.nextFloat() < perTick - (int) perTick ? 1 : 0);
        for (int i = 0; i < count; i++) {
            double x = eye.x + (random.nextDouble() - 0.5) * radius * 2, y = eye.y + (random.nextDouble() - 0.6) * radius, z = eye.z + (random.nextDouble() - 0.5) * radius * 2;
            if (!level.getBlockState(BlockPos.containing(x, y, z)).isAir()) continue;
            // Glow motes right at the camera turn into big lime blobs: keep them a few blocks out as small sparks.
            if (type == ParticleTypes.GLOW && eye.distanceToSqr(x, y, z) < 36) continue;
            level.addParticle(type, x, y, z, vx, -0.002, vz);
        }
    }

    private static void playSounds(Minecraft client, ClientLevel level, float intensity) {
        RandomSource random = level.getRandom();
        Vec3 eye = client.player.getEyePosition();
        // Deep Dark: every so often, a slow, distant heartbeat.
        if (deepDark > 0.6f && --heartbeatIn <= 0) {
            if (heartbeatsLeft == 0) heartbeatsLeft = 4;
            play(level, eye, SoundEvents.WARDEN_HEARTBEAT, 0.25f * deepDark * intensity, 0.8f);
            heartbeatsLeft--;
            heartbeatIn = heartbeatsLeft > 0 ? 22 : 600 + random.nextInt(900);
        }
        if (--soundIn > 0) return;
        soundIn = 80 + random.nextInt(200);
        if (paleGarden > 0.6f && random.nextFloat() < 0.6f)
            playAround(level, eye, random, SoundEvents.CREAKING_HEART_IDLE, 0.35f * paleGarden * intensity, 0.7f + random.nextFloat() * 0.2f);
        if (cave > 0.6f)
            playAround(level, eye, random, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 0.5f * cave * intensity, 0.8f + random.nextFloat() * 0.4f);
    }

    private static void playAround(ClientLevel level, Vec3 eye, RandomSource random, SoundEvent sound, float volume, float pitch) {
        double angle = random.nextDouble() * Math.PI * 2, distance = 6 + random.nextDouble() * 10;
        level.playLocalSound(eye.x + Math.cos(angle) * distance, eye.y + (random.nextDouble() - 0.3) * 4, eye.z + Math.sin(angle) * distance,
                sound, SoundSource.AMBIENT, volume, pitch, false);
    }

    private static void play(ClientLevel level, Vec3 eye, SoundEvent sound, float volume, float pitch) {
        level.playLocalSound(eye.x, eye.y, eye.z, sound, SoundSource.AMBIENT, volume, pitch, false);
    }

    private static float approach(float value, float target, float step) {
        return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
