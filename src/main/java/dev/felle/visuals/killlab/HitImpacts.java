package dev.felle.visuals.killlab;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Turns each hit into an impact: a wave over the body, a burst at the point of contact and a ripple on the ground. */
public final class HitImpacts {
    private static final long DURATION_NANOS = 420_000_000L;
    private static final double MAX_GROUND_GAP = 1.2;
    private static final ImpactSettings SETTINGS = ImpactSettings.load();
    private static final Int2ObjectOpenHashMap<Hit> ACTIVE = new Int2ObjectOpenHashMap<>();

    /** One blow on one entity; {@code y} is the world height it landed at. */
    public record Hit(long startNanos, double y, int color, float strength) {
        public float progress() { return Math.clamp((System.nanoTime() - startNanos) / (float) DURATION_NANOS, 0f, 1f); }
    }

    private HitImpacts() {}

    public static ImpactSettings settings() { return SETTINGS; }

    /** An entity still needs a current hit before the wave can replace its damage tint. */
    public static boolean replacesRedTint() { return SETTINGS.enabled && SETTINGS.bodyWave && KillLab.settings().enabled; }

    /** Called when the server reports damage to an entity this client can see. */
    public static void onDamage(LivingEntity entity, DamageSource source) {
        if (!SETTINGS.enabled || !KillLab.settings().enabled) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer you = mc.player;
        if (you == null || entity == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) return;
        if (SETTINGS.onlyMyHits && source.getEntity() != you) return;
        if (entity.distanceToSqr(you) > 96 * 96) return;
        Vec3 from = source.getSourcePosition();
        if (from == null && source.getEntity() != null) from = source.getEntity().getEyePosition();
        double h = entity.getBbHeight(), width = entity.getBbWidth() * 0.5;
        double x = entity.getX(), y = entity.getY(), z = entity.getZ();
        double hitY = y + h * 0.62, hitX = x, hitZ = z;
        float dirX = 0, dirZ = 0;
        if (from != null) {
            double dx = from.x - x, dz = from.z - z, length = Math.sqrt(dx * dx + dz * dz);
            if (length > 1e-3) {
                dirX = (float) (dx / length); dirZ = (float) (dz / length);
                hitX = x + dirX * width; hitZ = z + dirZ * width;
            }
            hitY = Math.clamp(from.y, y + h * 0.2, y + h * 0.92);
        }
        ACTIVE.put(entity.getId(), new Hit(System.nanoTime(), hitY, SETTINGS.color, SETTINGS.strength));
        GroundPatch ground = groundUnder(entity);
        double groundY = ground == null ? y : Double.isNaN(ground.top(0, 0)) ? y : ground.top(0, 0);
        KillLab.world().impact(SETTINGS, x, z, ground, groundY, inView(entity, hitX, hitY, hitZ), entity.getBbWidth(), hitX, hitY, hitZ, dirX, dirZ);
        dev.felle.visuals.lighting.DynamicLights.flash(hitX, hitY, hitZ, Math.round(8 * Math.min(1.5f, SETTINGS.strength)), SETTINGS.color, 260);
    }

    /** The flash draws over bodies, so it must not also show through a wall. */
    private static boolean inView(LivingEntity entity, double x, double y, double z) {
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        return entity.level().clip(new ClipContext(camera, new Vec3(x, y, z), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }

    /** The ground around an entity, or null when it is off the ground by more than a short step. */
    static GroundPatch groundUnder(LivingEntity entity) {
        Level level = entity.level();
        GroundPatch patch = new GroundPatch(Mth.floor(entity.getX()), Mth.floor(entity.getZ()));
        int feet = Mth.floor(entity.getY());
        boolean nearGround = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = -GroundPatch.RADIUS; dz <= GroundPatch.RADIUS; dz++) for (int dx = -GroundPatch.RADIUS; dx <= GroundPatch.RADIUS; dx++) {
            for (int y = feet + 2; y >= feet - 4; y--) {
                pos.set(patch.centerX + dx, y, patch.centerZ + dz);
                var shape = level.getBlockState(pos).getCollisionShape(level, pos);
                if (shape.isEmpty()) continue;
                float top = y + (float) shape.max(net.minecraft.core.Direction.Axis.Y);
                patch.set(dx, dz, top);
                if (dx == 0 && dz == 0 && entity.getY() - top < MAX_GROUND_GAP) nearGround = true;
                break;
            }
        }
        return nearGround ? patch : null;
    }

    /** The running impact on this entity, or null. */
    public static Hit active(int id) {
        if (ACTIVE.isEmpty() || !SETTINGS.enabled || !KillLab.settings().enabled) return null;
        Hit hit = ACTIVE.get(id);
        if (hit != null && hit.progress() >= 1f) { ACTIVE.remove(id); return null; }
        return hit;
    }

    // A hit can leave the view, die or unload before the next extraction. Retire
    // these entries on the client tick as well as when an entity is rendered.
    static void tick() {
        if (ACTIVE.isEmpty()) return;
        if (!SETTINGS.enabled) { clear(); return; }
        long now = System.nanoTime();
        var values = ACTIVE.values().iterator();
        while (values.hasNext()) {
            if (now - values.next().startNanos() >= DURATION_NANOS) values.remove();
        }
    }

    static void clear() { ACTIVE.clear(); }

    public static boolean hidesParticle(ParticleOptions options) {
        if (!SETTINGS.enabled || !SETTINGS.hideVanillaParticles || !KillLab.settings().enabled) return false;
        var type = options.getType();
        return type == ParticleTypes.CRIT || type == ParticleTypes.ENCHANTED_HIT || type == ParticleTypes.DAMAGE_INDICATOR || type == ParticleTypes.SWEEP_ATTACK;
    }
}
