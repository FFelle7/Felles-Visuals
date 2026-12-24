package dev.felle.visuals.lighting;

import dev.felle.visuals.FellesVisualsClient;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.cubemob.MagmaCube;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Dynamic lights, like OptiFine's: torches and other light items in hand (yours and everyone's), dropped
 * light items, burning entities and glowing mobs light up the world around them as they move. The light
 * is added to vanilla block light where chunks are meshed and entities are lit, and the sections a light
 * moves through are re-meshed. With coloured lights on, the light takes the item's colour.
 */
public final class DynamicLights {
    /** x, y, z, level (0..15), rgb. Replaced as a whole each tick; read from mesher threads. */
    private record Light(double x, double y, double z, float level, int rgb) {}

    private static volatile Light[] lights = new Light[0];
    private static final Set<Long> litSections = new HashSet<>();
    private static final Light[] NO_LIGHTS = new Light[0];
    /** Moving a light re-meshes every section it reaches, which is the costly part: do it at most every few ticks. */
    private static int sinceRebuild;
    private static boolean rebuildPending;
    /** Short-lived lights (Kill Lab flashes): light plus the time it goes out (ms). */
    private static final List<Object[]> FLASHES = new ArrayList<>();

    /** A brief coloured light at a point, e.g. a lightning strike or embers from a death effect. */
    public static void flash(double x, double y, double z, float level, int rgb, long durationMs) {
        if (!FellesVisualsClient.settings().dynamicLights) return;
        FLASHES.add(new Object[] {new Light(x, y, z, level, rgb), System.currentTimeMillis() + durationMs, durationMs});
    }

    private DynamicLights() {}

    /** Dynamic block light (0..15) at a block. Thread-safe. */
    public static int levelAt(int x, int y, int z) {
        Light[] current = lights;
        if (current.length == 0) return 0;
        float best = 0f;
        for (Light light : current) {
            double dx = x + 0.5 - light.x, dy = y + 0.5 - light.y, dz = z + 0.5 - light.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 >= light.level * light.level) continue;
            best = Math.max(best, light.level - (float) Math.sqrt(d2));
        }
        return Math.min(15, Math.round(best));
    }

    /** Coloured dynamic light (packed 0..15 per channel like {@link ColorLightField#at}) at a block. */
    public static int colorAt(int x, int y, int z) {
        Light[] current = lights;
        int r = 0, g = 0, b = 0;
        for (Light light : current) {
            double dx = x + 0.5 - light.x, dy = y + 0.5 - light.y, dz = z + 0.5 - light.z;
            float value = light.level - (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (value <= 0f) continue;
            r = Math.max(r, Math.round(value * ((light.rgb >> 16) & 255) / 255f));
            g = Math.max(g, Math.round(value * ((light.rgb >> 8) & 255) / 255f));
            b = Math.max(b, Math.round(value * (light.rgb & 255) / 255f));
        }
        return Math.min(15, r) | Math.min(15, g) << 4 | Math.min(15, b) << 8;
    }

    public static void tick(Minecraft client) {
        var s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        List<Light> found = new ArrayList<>();
        if (s.dynamicLights && level != null && client.player != null) {
            var eye = client.player.position();
            for (Entity entity : level.entitiesForRendering()) {
                if (entity.distanceToSqr(eye) > 64 * 64) continue;
                Light light = lightOf(entity, s);
                if (light != null) found.add(light);
            }
        }
        // Flashes fade out over their lifetime.
        long nowMs = System.currentTimeMillis();
        FLASHES.removeIf(f -> (long) f[1] <= nowMs);
        for (Object[] f : FLASHES) {
            Light light = (Light) f[0];
            float left = ((long) f[1] - nowMs) / (float) (long) f[2];
            found.add(new Light(light.x, light.y, light.z, light.level * (0.35f + 0.65f * left), light.rgb));
        }
        Light[] next = found.isEmpty() ? NO_LIGHTS : found.toArray(new Light[0]);
        boolean changed = !sameLights(lights, next);
        lights = next;
        sinceRebuild++;
        if (changed) rebuildPending = true;
        if (level == null || client.player == null || !rebuildPending) return;
        // A light that keeps moving is re-meshed at the chosen rate, not on every step it takes. A change that
        // arrives between passes waits for the next one, so the last position is never lost.
        int interval = Math.clamp(Math.round(20f / Math.max(1f, s.dynamicLightRate)), 1, 10);
        if (sinceRebuild < interval) return;
        rebuildPending = false;
        sinceRebuild = 0;
        // Re-mesh every section a light touches now or touched at the last pass (moved, appeared or went out).
        Set<Long> touched = new HashSet<>();
        for (Light light : next) {
            int reach = (int) Math.ceil(light.level);
            int x0 = (int) Math.floor(light.x - reach) >> 4, x1 = (int) Math.floor(light.x + reach) >> 4;
            int y0 = (int) Math.floor(light.y - reach) >> 4, y1 = (int) Math.floor(light.y + reach) >> 4;
            int z0 = (int) Math.floor(light.z - reach) >> 4, z1 = (int) Math.floor(light.z + reach) >> 4;
            for (int sx = x0; sx <= x1; sx++) for (int sy = y0; sy <= y1; sy++) for (int sz = z0; sz <= z1; sz++) touched.add(SectionPos.asLong(sx, sy, sz));
        }
        Set<Long> dirty = new HashSet<>(touched);
        dirty.addAll(litSections);
        // Sections around the camera are rebuilt immediately (like a block you place), the rest soon after.
        var extractor = (dev.felle.visuals.mixin.LevelExtractorAccessor) (Object) Minecraft.getInstance().levelExtractor;
        SectionPos camera = SectionPos.of(Minecraft.getInstance().player.blockPosition());
        for (long key : dirty) {
            int sx = SectionPos.x(key), sy = SectionPos.y(key), sz = SectionPos.z(key);
            boolean urgent = Math.abs(sx - camera.x()) <= 1 && Math.abs(sy - camera.y()) <= 1 && Math.abs(sz - camera.z()) <= 1;
            extractor.fellesvisuals$setSectionDirty(sx, sy, sz, urgent);
        }
        litSections.clear();
        litSections.addAll(touched);
    }

    /** Lights count as moved every quarter block, so the light glides along with its holder instead of jumping. */
    private static boolean sameLights(Light[] a, Light[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (Math.floor(a[i].x * 4) != Math.floor(b[i].x * 4) || Math.floor(a[i].y * 4) != Math.floor(b[i].y * 4) || Math.floor(a[i].z * 4) != Math.floor(b[i].z * 4)
                    || Math.round(a[i].level * 4) != Math.round(b[i].level * 4) || a[i].rgb != b[i].rgb) return false;
        }
        return true;
    }

    private static Light lightOf(Entity entity, dev.felle.visuals.SkySettings s) {
        float level = 0f;
        int rgb = 0xFFB977;
        if (entity instanceof LivingEntity living) {
            ItemStack main = living.getMainHandItem(), off = living.getOffhandItem();
            int mainValue = itemLight(main), offValue = itemLight(off);
            if (mainValue > level) { level = mainValue; rgb = itemColor(main); }
            if (offValue > level) { level = offValue; rgb = itemColor(off); }
        } else if (entity instanceof ItemEntity item && s.dynamicLightsItems) {
            int value = itemLight(item.getItem());
            if (value > 0) { level = value; rgb = itemColor(item.getItem()); }
        }
        if (s.dynamicLightsEntities) {
            if (entity.isOnFire() && level < 15) { level = 15; rgb = 0xFF9A50; }
            if (entity instanceof Blaze && level < 10) { level = 10; rgb = 0xFFB060; }
            if (entity instanceof MagmaCube && level < 8) { level = 8; rgb = 0xFF8A40; }
            if (entity instanceof AbstractHurtingProjectile && level < 12) { level = 12; rgb = 0xFF9A50; }
        }
        if (level <= 0f) return null;
        return new Light(entity.getX(), entity.getY() + entity.getBbHeight() * 0.6, entity.getZ(), level, rgb);
    }

    /** Light level an item gives in hand: its block's light, plus a few glowing items. */
    public static int itemLight(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        if (stack.getItem() instanceof BlockItem block) return block.getBlock().defaultBlockState().getLightEmission();
        if (stack.is(Items.LAVA_BUCKET)) return 15;
        if (stack.is(Items.BLAZE_ROD) || stack.is(Items.BLAZE_POWDER)) return 10;
        if (stack.is(Items.GLOWSTONE_DUST) || stack.is(Items.GLOW_INK_SAC) || stack.is(Items.GLOW_BERRIES)) return 8;
        if (stack.is(Items.NETHER_STAR)) return 12;
        if (stack.is(Items.MAGMA_CREAM)) return 8;
        if (stack.is(Items.SPECTRAL_ARROW)) return 8;
        return 0;
    }

    public static int itemColor(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem block)
            return LightPalette.color(block.getBlock().defaultBlockState(), Minecraft.getInstance().level, BlockPos.ZERO);
        if (stack.is(Items.LAVA_BUCKET) || stack.is(Items.MAGMA_CREAM) || stack.is(Items.BLAZE_ROD) || stack.is(Items.BLAZE_POWDER)) return 0xFF9A50;
        if (stack.is(Items.GLOW_INK_SAC)) return 0x8CF0D8;
        if (stack.is(Items.NETHER_STAR)) return 0xF4EEFF;
        return 0xFFDDA0;
    }
}
