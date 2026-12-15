package dev.felle.visuals.killlab;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.felle.visuals.world.WorldMesh;
import java.nio.file.Path;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.random.RandomGenerator;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

/**
 * Kill Lab runtime: notices deaths on the client, plays the chosen preset's effects and sound, and supplies
 * the body motion the entity renderer applies during the one-second death. Client-only; nothing is sent.
 */
public final class KillLab {
    public static final RenderStateDataKey<DeathMotion> MOTION = RenderStateDataKey.create(() -> "fellesvisuals:death_motion");
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("killlab.json");
    // The disabled module still exposes MOTION to mixins. Allocate the pool and meshes only on demand.
    private static KillParticles particles;
    private static KillFxRenderer renderer;
    private static final IntOpenHashSet PLAYED = new IntOpenHashSet();
    private static final IntOpenHashSet DYING = new IntOpenHashSet();
    private static KillLabSettings settings;
    private static long lastNanos;
    private static ClientLevel level;

    private KillLab() {}

    public static KillLabSettings settings() {
        if (settings == null) settings = KillLabSettings.load(FILE);
        return settings;
    }

    public static void save() { settings().save(FILE); }

    /** The preset that plays when this entity dies, or null for vanilla. */
    public static KillPreset presetFor(LivingEntity entity) {
        if (!settings().enabled) return null;
        String id = EntityType.getKey(entity.getType()).toString();
        return settings().resolve(entity instanceof Player, id);
    }

    static KillParticles world() {
        if (particles == null) particles = new KillParticles(4096, RandomGenerator.getDefault());
        return particles;
    }

    public static void tick(Minecraft client) {
        ClientLevel current = client.level != null && settings().enabled ? client.level : null;
        if (current != level) {
            level = current;
            lastNanos = 0;
            particles = null;
            renderer = null;
            PLAYED.clear();
            DYING.clear();
            PixelDust.clear();
            HitImpacts.clear();
        }
        if (level == null) return;
        HitImpacts.tick();
        DYING.clear();
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || living.deathTime <= 0) continue;
            DYING.add(living.getId());
            if (!PLAYED.add(living.getId())) continue;
            KillPreset preset = presetFor(living);
            if (preset == null) continue;
            if (preset.motion == DeathMotion.DISSOLVE) PixelDust.begin(living.getId(), living.getX(), living.getY(), living.getZ(), living.getBbHeight(), preset.colorA, 0.75f + preset.amount * 0.5f);
            if (preset.effectA != DeathEffect.NONE || preset.effectB != DeathEffect.NONE) {
                KillParticles pool = world();
                pool.nextGround(preset.effectA == DeathEffect.SHOCKWAVE || preset.effectB == DeathEffect.SHOCKWAVE ? HitImpacts.groundUnder(living) : null);
                pool.play(preset, living.getX(), living.getY(), living.getZ(), living.getBbWidth(), living.getBbHeight());
            }
            playSound(preset, living.getX(), living.getY(), living.getZ());
            worldTouches(level, living, preset);
            if (preset.effectA == DeathEffect.SHOCKWAVE || preset.effectB == DeathEffect.SHOCKWAVE || preset.effectA == DeathEffect.LIGHTNING || preset.effectB == DeathEffect.LIGHTNING)
                dev.felle.visuals.surface.SurfaceMemory.onExplosion(level, living.position(), 1.2f);
        }
        if (DYING.isEmpty()) PLAYED.clear();
        else PLAYED.retainAll(DYING);
    }

    /**
     * In the world (not the preview): effects briefly light their surroundings in their colour, and vanilla
     * particles tie them to the place: ground debris, totem sparkles, electric sparks, soul flames.
     */
    private static void worldTouches(ClientLevel level, LivingEntity living, KillPreset preset) {
        double x = living.getX(), y = living.getY(), z = living.getZ(), mid = y + living.getBbHeight() * 0.6;
        var random = level.getRandom();
        for (DeathEffect effect : new DeathEffect[] {preset.effectA, preset.effectB}) {
            switch (effect) {
                case LIGHTNING -> {
                    dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 15, 0xC8D8FF, 450);
                    for (int i = 0; i < 24; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,
                            x + (random.nextDouble() - 0.5), mid + (random.nextDouble() - 0.5), z + (random.nextDouble() - 0.5), 0, 0, 0);
                }
                case EMBERS -> {
                    dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 10, 0xFF8A3A, 1400);
                    for (int i = 0; i < 6; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.LAVA, x, y + 0.3, z, 0, 0, 0);
                }
                case SOUL_WISPS -> {
                    dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 9, preset.colorA, 1800);
                    for (int i = 0; i < 8; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.SOUL,
                            x + (random.nextDouble() - 0.5) * 0.6, y + random.nextDouble() * living.getBbHeight(), z + (random.nextDouble() - 0.5) * 0.6, 0, 0.04, 0);
                }
                case TOTEM_RINGS -> {
                    dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 11, preset.colorA, 1100);
                    for (int i = 0; i < 40; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                            x, mid, z, (random.nextDouble() - 0.5) * 0.8, random.nextDouble() * 0.6, (random.nextDouble() - 0.5) * 0.8);
                }
                case SHOCKWAVE, DUST, SHATTER -> {
                    if (effect == DeathEffect.SHOCKWAVE) dev.felle.visuals.lighting.DynamicLights.flash(x, y + 0.3, z, 12, preset.colorA, 350);
                    // Debris from the block they stood on.
                    var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(x, y - 0.2, z));
                    if (!ground.isAir()) {
                        var debris = new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, ground);
                        int count = effect == DeathEffect.SHOCKWAVE ? 36 : 16;
                        for (int i = 0; i < count; i++) {
                            double angle = random.nextDouble() * Math.PI * 2, speed = 0.15 + random.nextDouble() * 0.25;
                            level.addParticle(debris, x, y + 0.1, z, Math.cos(angle) * speed, 0.2 + random.nextDouble() * 0.2, Math.sin(angle) * speed);
                        }
                    }
                }
                case GLITCH -> {
                    dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 8, preset.colorA, 600);
                    for (int i = 0; i < 10; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,
                            x + (random.nextDouble() - 0.5), y + random.nextDouble() * living.getBbHeight(), z + (random.nextDouble() - 0.5), 0, 0, 0);
                }
                case CONFETTI -> dev.felle.visuals.lighting.DynamicLights.flash(x, mid, z, 7, preset.colorB, 700);
                default -> {}
            }
        }
    }

    public static void playSound(KillPreset preset, double x, double y, double z) {
        if (preset.sound.soundId == null || Minecraft.getInstance().level == null) return;
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.withDefaultNamespace(preset.sound.soundId));
        if (event != null) Minecraft.getInstance().level.playLocalSound(x, y, z, event, SoundSource.PLAYERS, 0.9f, 1f, false);
    }

    /** Hide vanilla's grey death puff when the preset replaces it. */
    public static boolean hidePoof(LivingEntity entity) {
        KillPreset preset = settings().enabled ? presetFor(entity) : null;
        return preset != null && preset.hideVanillaPoof;
    }

    public static void render(LevelRenderContext context) {
        if (level == null || !settings().enabled) return;
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        if (particles != null && particles.hasWork()) {
            particles.update(dt);
            if (particles.hasWork()) {
                if (renderer == null) renderer = new KillFxRenderer();
                renderer.render(context, particles);
            }
        }
        PixelDust.render(context, dt);
    }

    /**
     * Applies a death motion in the entity's model space (blocks / entity scale, y up) after its body
     * rotation. {@code progress} runs 0..1 over vanilla's 20-tick death.
     */
    public static void applyMotion(PoseStack pose, DeathMotion motion, float deathTime, float height, boolean preview) {
        float p = Math.clamp((deathTime - 1f) / 19f, 0f, 1f);
        float ease = 1f - (1f - p) * (1f - p) * (1f - p);
        switch (motion) {
            case VANILLA -> {}
            case DISSOLVE -> {
                // In the world the body stands still while it comes apart; a preview, which has no world, draws down instead.
                if (preview) {
                    float remain = 1f - p;
                    pose.translate(0f, height * (1f - remain) * 0.5f, 0f);
                    pose.scale(1f, remain, 1f);
                }
            }
            case INSTANT -> {} // Entity submission is suppressed before its model and layers are queued.
            case COLLAPSE -> {
                // Knees give, then the body tips forward with a small settle.
                float tip = ease * 90f + (float) Math.sin(p * Math.PI) * 6f;
                pose.translate(0f, -0.15f * ease, 0f);
                pose.rotateDegrees(Axis.XP, tip);
            }
            case FLOAT -> {
                pose.translate(0f, 1.6f * p * p, 0f);
                pose.rotateDegrees(Axis.YP, 220f * ease);
                pose.rotateDegrees(Axis.XP, -18f * ease);
            }
            case FREEZE_SHATTER -> {
                float shake = p < 0.75f ? 0.025f * (float) Math.sin(deathTime * 9.0) : 0f;
                pose.translate(shake, 0f, -shake);
                float shrink = p < 0.75f ? 1f : 1f - (p - 0.75f) / 0.25f;
                pose.translate(0f, height * 0.5f * (1f - shrink), 0f);
                pose.scale(shrink, shrink, shrink);
            }
            case SINK -> pose.translate(0f, -height * 1.05f * ease, 0f);
            case LAUNCH -> {
                pose.translate(0f, 2.4f * (float) Math.sin(p * Math.PI * 0.85), -1.6f * ease);
                pose.rotateDegrees(Axis.XP, -540f * ease);
            }
            case SPIN -> {
                pose.rotateDegrees(Axis.YP, 1080f * ease);
                float shrink = 1f - 0.9f * p * p;
                pose.translate(0f, height * 0.5f * (1f - shrink), 0f);
                pose.scale(shrink, shrink, shrink);
            }
        }
    }
}
