package dev.felle.visuals.weather;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.SkySettings;
import java.util.List;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * Premium rain columns. Replaces vanilla's column build with: a translucent grey tint, density
 * control, a clear space around the player and wind that slants the streaks. Rain varies per column in drop
 * set, drop scale, speed and opacity: near columns use the defined drops (left half of rain.png), distant ones
 * the fine streaks (right half). Slow world-space noise makes drifting heavier shafts within the veil.
 * Optional drifting snow reuses Minecraft's texture, local lighting and exposed column limits.
 */
public final class PrecipitationBuilder {
    /** Neutral grey rain, and the cool blue cast the "Rain tint" slider mixes in. */
    private static final int RAIN_GREY = 0xC8C8C8, RAIN_BLUE = 0xB4CCEC;
    private static final float INV_255 = 1f / 255f;
    private static final long START = System.nanoTime();

    private PrecipitationBuilder() {}

    static int rainColour(float tint) {
        float t = Math.clamp(tint, 0f, 1f);
        int r = Math.round(((RAIN_GREY >> 16) & 255) * (1 - t) + ((RAIN_BLUE >> 16) & 255) * t);
        int g = Math.round(((RAIN_GREY >> 8) & 255) * (1 - t) + ((RAIN_BLUE >> 8) & 255) * t);
        int b = Math.round((RAIN_GREY & 255) * (1 - t) + (RAIN_BLUE & 255) * t);
        return r << 16 | g << 8 | b;
    }

    private static float rainSlant(float gust) { return 0.32f + 0.16f * gust; }

    private static float snowSlant(float drift, float squall) { return drift * (0.09f + 0.31f * squall); }

    /**
     * Cull only columns entirely behind the view. Their tops lean upwind, so a headwind can
     * bring a column rooted behind the camera into view. Pitch can expose its far end too.
     * Keep the existing extra room for billboard width, camera bob and small view rotations.
     */
    public static float behindCutoff(int radius, float pitch, float windForward, SkySettings settings) {
        float rainReach = settings.premiumPrecipitation ? rainSlant(1f) * 2f * radius : 0f;
        float snowReach = snowSlant(settings.snowDrift, 1f) * 5f;
        float lean = Math.max(0f, -windForward) * Math.max(rainReach, snowReach);
        float tilt = (radius + 1f) * (float) Math.tan(Math.toRadians(Math.abs(pitch)));
        return -4.5f - lean - tilt;
    }

    public static void build(VertexConsumer builder, List<WeatherEffectRenderer.ColumnInstance> columns, Vec3 camera,
                             int radius, float intensity, SkySettings s) {
        int n = columns.size();
        if (n == 0) return;
        float windX = WeatherController.windX(), windZ = WeatherController.windZ(), storm = WeatherController.storm();
        // Horizontal travel per block of fall: rain leans, further in gusts.
        float slant = rainSlant(WeatherController.windGust());
        // The top is upwind of the point of contact.
        float windSlantX = -windX * slant, windSlantZ = -windZ * slant;
        float clear = s.rainClearRadius, density = Math.min(1f, s.rainAmount);
        float strength = 0.62f * s.rainStreakOpacity * (1f + 0.2f * storm) * Math.max(1f, s.rainAmount * 0.85f) * intensity;
        // Rain shafts: the noise field rides the wind and creeps on its own, so heavier patches pass by slowly.
        double creep = (System.nanoTime() - START) * 1.5e-10;
        double shaftX = WeatherController.windOffsetX() * 1.8 + creep;
        double shaftZ = WeatherController.windOffsetZ() * 1.8 + creep * 0.6;
        int rgb = rainColour(s.rainTint);

        float dropScale = 1f / s.rainDropLength;
        float clearPlus2_5 = clear + 2.5f;
        float clearPlus2 = clear + 2f;
        float clearPlus3 = clear + 3f;
        float clearPlus9 = clear + 9f;
        float radiusMinus1_5 = radius - 1.5f;
        float radiusPlus0_5 = radius + 0.5f;
        float radius85 = radius * 0.85f;
        float shaftMaxDist = Math.max(clearPlus3, radius * 0.55f);
        float stormBoost = s.rainBands * (0.95f + 0.35f * storm);
        boolean denserFar = s.rainDenserFar;
        float streakWidth = s.rainStreakWidth;
        double camX = camera.x, camY = camera.y, camZ = camera.z;

        // WeatherEffectRendererMixin already culled columns using the full extraction radius.
        for (int idx = 0; idx < n; idx++) {
            WeatherEffectRenderer.ColumnInstance column = columns.get(idx);
            int cx = column.x(), cz = column.z();
            float relativeX = (float) (cx + 0.5 - camX), relativeZ = (float) (cz + 0.5 - camZ);
            // Single integer mix provides independent uncorrelated pseudo-random slices for all per-column attributes.
            int h = mix(cx, cz);
            if (density < 1f && ((h & 0xFF) * INV_255) > density) { skip(builder); continue; }
            float variation = ((h >>> 8) & 0xFF) * INV_255;
            float distance = (float) Math.sqrt(relativeX * relativeX + relativeZ * relativeZ);
            float near = smoothstep(clear, clearPlus2_5, distance);
            float edge = 1f - smoothstep(radiusMinus1_5, radiusPlus0_5, distance);
            float alpha = strength * near * edge;
            boolean defined = (((h >>> 16) & 0xFF) * INV_255) > smoothstep(clearPlus3, clearPlus9, distance);
            float veil = denserFar ? 0.7f + 0.3f * smoothstep(4f, radius85, distance) : 0.85f;
            alpha *= (defined ? 1f : veil) * (0.55f + variation * 0.6f);
            if (stormBoost > 0) {
                float shaft = band(cx - shaftX, cz - shaftZ);
                alpha *= 1f + shaft * (0.38f + 0.62f * smoothstep(clearPlus2, shaftMaxDist, distance)) * stormBoost;
            }
            if (alpha < 0.004f) { skip(builder); continue; }
            int color = ARGB.color(Math.round(Math.min(1f, alpha) * 255f), rgb);
            // Column quads face the camera: their width runs perpendicular to the view direction.
            float inverse = distance < 1e-3f ? 0f : 0.5f / distance;
            float halfX = -relativeZ * inverse, halfZ = relativeX * inverse;
            if (distance < 1e-3f) halfX = 0.5f;
            float width = streakWidth * (0.72f + variation * 0.48f);
            halfX *= width; halfZ *= width;
            int topY = column.topY(), bottomY = column.bottomY();
            float y1 = (float) (topY - camY), y0 = (float) (bottomY - camY);
            float height = topY - bottomY;
            float leanX = windSlantX * height, leanZ = windSlantZ * height;
            int h2 = (h ^ (h >>> 15)) * 0x2c1b3c6d;
            float streakHash = ((h >>> 24) & 0x7F) * (1f / 127f);
            float streakLength = (0.22f + 0.08f * streakHash) * dropScale;
            boolean mirror = (h2 & 1) != 0;
            float u0 = defined ? (mirror ? 0.5f : 0f) : (mirror ? 1f : 0.5f), u1 = u0 + (mirror ? -0.5f : 0.5f);
            float speedHash = ((h2 >>> 8) & 0xFF) * INV_255;
            float k = Math.round((24f + speedHash * 17f) * dropScale) * (1f / 32f);
            float offset = column.vOffset() * k + variation * 7f;
            // Anchor to the actual height of each end. Stepping up a block must not restart every streak.
            float v0 = -topY * streakLength + offset, v1 = -bottomY * streakLength + offset;
            int light = column.lightCoords();
            builder.addVertex(relativeX - halfX + leanX, y1, relativeZ - halfZ + leanZ).setUv(u0, v0).setColor(color).setLight(light);
            builder.addVertex(relativeX + halfX + leanX, y1, relativeZ + halfZ + leanZ).setUv(u1, v0).setColor(color).setLight(light);
            builder.addVertex(relativeX + halfX, y0, relativeZ + halfZ).setUv(u1, v1).setColor(color).setLight(light);
            builder.addVertex(relativeX - halfX, y0, relativeZ - halfZ).setUv(u0, v1).setColor(color).setLight(light);
        }
    }

    /** Split the noise into integer cells and local fractions before converting to float. */
    static float band(double x, double z) {
        float broad = noise(x / 14.0, z / 23.0);
        float detail = noise(x / 5.0 + 31.0, z / 7.0);
        return (smoothstep(0.26f, 0.74f, broad * 0.68f + detail * 0.32f) - 0.5f) * 1.32f;
    }

    public static void snow(VertexConsumer out, List<WeatherEffectRenderer.ColumnInstance> columns, Vec3 cam,
                            int radius, float intensity, float drift) {
        if (columns.isEmpty()) return;
        float squall = WeatherController.blizzard();
        float wind = snowSlant(drift, squall);
        float wx = WeatherController.windX() * wind, wz = WeatherController.windZ() * wind;
        double ox = WeatherController.windOffsetX(), oz = WeatherController.windOffsetZ();
        for (int i = 0; i < columns.size(); i++) {
            var c = columns.get(i);
            float x = (float) (c.x() + 0.5 - cam.x), z = (float) (c.z() + 0.5 - cam.z);
            float d = (float) Math.sqrt(x * x + z * z);
            if (d < 0.2f || d >= radius + 1) { skip(out); continue; }
            float seed = hash(c.x(), c.z());
            float near = smoothstep(0.2f, 2.8f, d), far = smoothstep(radius * 0.67f, radius + 1f, d);
            float gust = band(c.x() - ox * 3.0, c.z() - oz * 3.0);
            float alpha = intensity * (0.11f + 0.34f * near) * (1f - far)
                * (0.76f + seed * 0.46f) * (1f + gust * drift * (0.38f + 0.42f * squall));
            int color = ARGB.color(Math.round(255f * Math.min(1f, alpha)), 0xF2F8FF);
            float sideX = -z / d, sideZ = x / d, scale = 0.78f + 0.44f * seed;
            float hx = sideX * scale * 0.5f, hz = sideZ * scale * 0.5f;
            // A bounded eddy rides the wind. Projecting unbounded travel onto the billboard
            // would make flakes race across the texture when walking after a long session.
            float flutter = (float) Math.sin((ox + oz * 0.73) * 1.7 + seed * 31);
            float u = c.uOffset() - drift * (0.22f * flutter + 0.35f * (wx * sideX + wz * sideZ));
            float span = Math.min(5f, c.topY() - c.bottomY()) * (0.6f + seed * 0.4f);
            float tx = x - wx * span, tz = z - wz * span;
            float top = (float) (c.topY() - cam.y), bottom = (float) (c.bottomY() - cam.y);
            float vt = c.vOffset() - c.topY() * 0.25f / scale, vb = c.vOffset() - c.bottomY() * 0.25f / scale;
            int light = c.lightCoords();
            out.addVertex(tx - hx, top, tz - hz).setUv(u, vt).setColor(color).setLight(light);
            out.addVertex(tx + hx, top, tz + hz).setUv(u + 1, vt).setColor(color).setLight(light);
            out.addVertex(x + hx, bottom, z + hz).setUv(u + 1, vb).setColor(color).setLight(light);
            out.addVertex(x - hx, bottom, z - hz).setUv(u, vb).setColor(color).setLight(light);
        }
    }

    /** Vanilla draws rain then snow by column index, so a skipped column stays as an invisible, collapsed quad. */
    private static void skip(VertexConsumer builder) {
        for (int i = 0; i < 4; i++) builder.addVertex(0, -4096, 0).setUv(0, 0).setColor(0).setLight(0);
    }

    /** Same deterministic density mask as the vertex builder, before allocating a column. */
    public static boolean rainVisible(int x, int z, float amount) {
        return amount >= 1f || (mix(x, z) & 255) * INV_255 <= amount;
    }

    private static int mix(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return h ^ (h >>> 16);
    }

    static float hash(int x, int z) {
        return (mix(x, z) & 0xFFFFFF) * (1f / 0x1000000);
    }

    /** Fast float smooth value noise (0..1) on a unit lattice. */
    static float noise(double x, double z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        float fx = (float) (x - ix), fz = (float) (z - iz);
        fx = fx * fx * (3f - 2f * fx); fz = fz * fz * (3f - 2f * fz);
        float a = hash(ix, iz), b = hash(ix + 1, iz), c = hash(ix, iz + 1), d = hash(ix + 1, iz + 1);
        return a + (b - a) * fx + (c - a) * fz + (a - b - c + d) * fx * fz;
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Math.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
