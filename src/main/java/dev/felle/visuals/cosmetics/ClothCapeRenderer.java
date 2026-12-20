package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.weather.WeatherController;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/**
 * Draws capes as simulated cloth (one simulation per visible player). Called from the cape layer with the
 * pose already in the player's body space, cape anchor at the shoulders.
 */
public final class ClothCapeRenderer {
    private static final class Entry {
        final ClothSim sim = new ClothSim();
        double lastX, lastY, lastZ;
        float lastYaw;
        long lastNanos, seenNanos;
        float velocityX, velocityY, velocityZ, crouchOffset;
        /** 1 under open sky, low under a roof: indoors the wind barely reaches the cape. Eased so doorways don't snap. */
        float exposure = 1f;
        boolean motionReady;
        Object entityIdentity;
    }

    private static final Map<Integer, Entry> ENTRIES = new HashMap<>();
    /** Cloth steps per drawn picture for menu previews (the world's capes take up to 12). */
    private static final int PREVIEW_STEPS = 2;
    private static long lastCleanup;
    private static Object trackedLevel;

    private ClothCapeRenderer() {}

    public static void resetLevel() {
        ENTRIES.clear();
        trackedLevel = null;
    }

    /** Set on render states drawn in menus (previews), so they get their own cloth instead of fighting the world's. */
    public static final net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey<Boolean> PREVIEW =
            net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey.create(() -> "fellesvisuals:cloth_preview");

    public static boolean enabled() { return FellesVisualsClient.settings().clothCape; }

    public static boolean enabled(AvatarRenderState state) { return CosmeticLoadout.of(state, FellesVisualsClient.settings()).clothCape; }

    /**
     * Cloth maps the vanilla 64x32 cape layout, so it only takes capes known to use it: Mojang's downloaded capes and ours.
     * Capes from other clients (Lunar's HD and animated capes) keep their own rendering, which knows their layout;
     * drawing them as cloth showed a tiny corner of the texture, blown up.
     */
    public static boolean knownLayout(Identifier texture) {
        String namespace = texture.getNamespace();
        return namespace.equals("fellesvisuals") || namespace.equals("minecraft") && texture.getPath().startsWith("capes/");
    }

    /**
     * The camera player's body can be submitted by other renderers in first person, even though its cape is behind the
     * camera. Its sunlight shadow and inventory or lab previews, which deliberately render that player, keep the cape.
     */
    public static boolean behindCamera(AvatarRenderState state) {
        var client = net.minecraft.client.Minecraft.getInstance();
        boolean preview = Boolean.TRUE.equals(((net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState) state).getData(PREVIEW));
        return !preview && !dev.felle.visuals.lighting.SunShadows.castingEntities() && client.gui.screen() == null
                && client.options.getCameraType().isFirstPerson()
                && client.getCameraEntity() != null && state.id == client.getCameraEntity().getId();
    }

    /** The cloth this player's cape is drawn from, advanced to this frame. A second call in the same frame adds nothing. */
    static ClothSim simulate(AvatarRenderState state) { return advance(state).sim; }

    private static Entry advance(AvatarRenderState state) {
        long now = System.nanoTime();
        var client = net.minecraft.client.Minecraft.getInstance();
        var level = client.level;
        if (level != trackedLevel) { ENTRIES.clear(); trackedLevel = level; }
        boolean preview = Boolean.TRUE.equals(((net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState) state).getData(PREVIEW));
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        // Each preview tile has its own loadout object, so each keeps its own cloth.
        var loadout = CosmeticLoadout.of(state, null);
        int key = preview ? (loadout != null ? -2 - System.identityHashCode(loadout) : -1 - state.id) : state.id;
        Entry entry = ENTRIES.computeIfAbsent(key, id -> {
            Entry e = new Entry();
            e.lastX = state.x; e.lastY = state.y; e.lastZ = state.z; e.lastYaw = state.bodyRot; e.lastNanos = now;
            return e;
        });
        entry.seenNanos = now;
        float elapsed = (now - entry.lastNanos) / 1e9f;
        float dt = Math.min(0.1f, elapsed);
        // The same player drawn twice in a frame (e.g. the inventory) must not advance the cloth twice.
        if (dt > 0.0005f) {
            // Velocity from the entity's own per-tick motion: steady, unlike frame-to-frame positions.
            double vx, vy, vz;
            boolean flying = false;
            var entity = level == null || preview ? null : level.getEntity(state.id);
            if (entity != null) {
                vx = (entity.getX() - entity.xo) * 20; vy = (entity.getY() - entity.yo) * 20; vz = (entity.getZ() - entity.zo) * 20;
                flying = entity instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().flying;
            } else if (!preview) {
                vx = (state.x - entry.lastX) / dt; vy = (state.y - entry.lastY) / dt; vz = (state.z - entry.lastZ) / dt;
            } else vx = vy = vz = 0;
            double moved = Math.abs(state.x - entry.lastX) + Math.abs(state.y - entry.lastY) + Math.abs(state.z - entry.lastZ);
            if (moved > 12 || elapsed > .35f || entity != entry.entityIdentity) {
                // Reused entity IDs, teleports and returning to view never inherit another body's momentum.
                entry.sim.reset(); entry.motionReady = false;
                entry.velocityX = entry.velocityY = entry.velocityZ = 0f;
                entry.lastYaw = state.bodyRot;
                entry.crouchOffset = state.isCrouching ? .12f : 0f;
            }
            entry.entityIdentity = entity;
            if (moved > 12) vx = vy = vz = 0;
            // Flying glides: no jump bounce, and the cape streams back without flapping wildly.
            if (flying) vy *= 0.25;
            float yaw = (float) Math.toRadians(state.bodyRot);
            float forwardX = (float) -Math.sin(yaw), forwardZ = (float) Math.cos(yaw);
            float sway = settings.clothSway;
            float windScale = 4f * settings.clothWindResponse * sway;
            float movementScale = settings.clothMovementResponse * sway;
            boolean open = preview || level == null
                    || level.canSeeSky(net.minecraft.core.BlockPos.containing(state.x, state.y + 1.6, state.z));
            entry.exposure += ((open ? 1f : 0.15f) - entry.exposure) * (1f - (float) Math.exp(-dt * 2f));
            float windX = WeatherController.windX() * windScale * entry.exposure, windZ = WeatherController.windZ() * windScale * entry.exposure;
            // Smooth the actual shoulder velocity, then measure its acceleration for start/stop/landing inertia.
            float crouchOffset = state.isCrouching ? .12f : 0f;
            if (entry.motionReady) vy -= (crouchOffset - entry.crouchOffset) / dt;
            entry.crouchOffset = crouchOffset;
            float oldX = entry.velocityX, oldY = entry.velocityY, oldZ = entry.velocityZ;
            float k = 1f - (float) Math.exp(-dt * 12f);
            entry.velocityX += (Math.clamp((float) vx, -12f, 12f) - entry.velocityX) * k;
            entry.velocityY += (Math.clamp((float) vy, -12f, 8f) - entry.velocityY) * k;
            entry.velocityZ += (Math.clamp((float) vz, -12f, 12f) - entry.velocityZ) * k;
            float ax = entry.motionReady ? (entry.velocityX - oldX) / dt : 0f;
            float ay = entry.motionReady ? (entry.velocityY - oldY) / dt : 0f;
            float az = entry.motionReady ? (entry.velocityZ - oldZ) / dt : 0f;
            entry.motionReady = true;
            // No hard dead zone: a quiet breeze gives quiet fabric motion instead of disappearing.
            float airWorldX = windX - entry.velocityX * movementScale;
            float airWorldZ = windZ - entry.velocityZ * movementScale;
            float airBack = -(airWorldX * forwardX + airWorldZ * forwardZ);
            float airSide = airWorldX * forwardZ - airWorldZ * forwardX;
            float turnDegrees = wrap(state.bodyRot - entry.lastYaw);
            // A jump larger than any real turn in one frame is a cut (another view of the player), not a swing.
            // Previews spin the camera around the player, not the player: no swing from that.
            float turnRate = preview || Math.abs(turnDegrees) > 45f ? 0f : (float) Math.toRadians(turnDegrees) / dt;
            var parameters = new ClothSim.Parameters(settings.clothWeight, settings.clothStiffness, settings.clothDamping,
                    settings.clothTurnResponse * sway, movementScale);
            // A menu preview only needs its cape to flow: two steps a picture, however long ago the last one was.
            entry.sim.update(dt, airSide, airBack, entry.velocityY * movementScale, turnRate,
                    ax * forwardZ - az * forwardX, -(ax * forwardX + az * forwardZ), ay,
                    state.isCrouching, parameters, preview ? PREVIEW_STEPS : 12);
            entry.lastX = state.x; entry.lastY = state.y; entry.lastZ = state.z; entry.lastYaw = state.bodyRot; entry.lastNanos = now;
        }
        return entry;
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, Identifier texture) {
        Entry entry = advance(state);
        long now = entry.seenNanos;
        var settings = CosmeticLoadout.of(state, FellesVisualsClient.settings());
        // Close capes get the smoothest surface; far ones a lighter one.
        int detail = state.distanceToCameraSq > 24 * 24 || SkyCollection.piece(settings.capeTheme) ? 1 : 2;
        // A themed cape goes through the cosmetic shader: style and part in UV1 (the overlay slot), light colour as tint.
        CosmeticStyle themed = CapeManager.themedStyle(texture, settings);
        // Portal capes wear a portal's look (the Portal Lab's shader) in the cape's colour; the row travels in blue.
        var portal = themed == null ? null : dev.felle.visuals.portal.Portals.capeLook(settings.capeTheme);
        if (portal != null) {
            int row = 0xFF000000 | dev.felle.visuals.portal.Portals.capeRow(portal, settings.capeColor);
            collector.submitCustomGeometry(pose, dev.felle.visuals.portal.Portals.CAPE,
                    (p, out) -> emit(p, out, entry.sim, light, detail, row, OverlayTexture.NO_OVERLAY));
            return;
        }
        int color = themed == null ? -1 : 0xFF000000 | themed.surfaceTint(settings.capeColor);
        int overlay = themed == null ? OverlayTexture.NO_OVERLAY : themed.id | SurfaceWriter.CAPE << 16;
        collector.submitCustomGeometry(pose, themed == null ? RenderTypes.entityCutout(texture) : CosmeticPipelines.SURFACE,
                (p, out) -> emit(p, out, entry.sim, light, detail, color, overlay));
        if (now - lastCleanup > 5_000_000_000L) {
            lastCleanup = now;
            ENTRIES.values().removeIf(e -> now - e.seenNanos > 5_000_000_000L);
        }
    }

    private static final float HALF_THICKNESS = 0.5f / 16f; // a 1-pixel thick cloak, like the vanilla cape
    private static float[] px = new float[0], py = new float[0], pz = new float[0], nx = new float[0], ny = new float[0], nz = new float[0];

    /**
     * The cloth as a smooth surface: the pixel grid is interpolated with Catmull-Rom splines ({@code detail}
     * sub-steps per pixel), then drawn as a thick cloak: outside, inside, and the side and bottom edges, each
     * with the vanilla cape texture layout (outside 1..11, inside 12..22, edges 0..1, 11..12, bottom 11..21).
     */
    private static void emit(PoseStack.Pose pose, VertexConsumer out, ClothSim sim, int light, int detail, int color, int overlay) {
        int cols = ClothSim.COLUMNS, rows = ClothSim.ROWS;
        int nu = (cols - 1) * detail + 1, nv = (rows - 1) * detail + 1, n = nu * nv;
        if (px.length < n) { px = new float[n]; py = new float[n]; pz = new float[n]; nx = new float[n]; ny = new float[n]; nz = new float[n]; }
        for (int j = 0; j < nv; j++)
            for (int i = 0; i < nu; i++) {
                float gu = i / (float) detail, gv = j / (float) detail;
                int k = j * nu + i;
                px[k] = sample(sim, 0, gu, gv); py[k] = sample(sim, 1, gu, gv); pz[k] = sample(sim, 2, gu, gv);
            }
        for (int j = 0; j < nv; j++)
            for (int i = 0; i < nu; i++) {
                int k = j * nu + i;
                int l = j * nu + Math.max(0, i - 1), r = j * nu + Math.min(nu - 1, i + 1), u = Math.max(0, j - 1) * nu + i, d = Math.min(nv - 1, j + 1) * nu + i;
                float ax = px[r] - px[l], ay = py[r] - py[l], az = pz[r] - pz[l];
                float bx = px[d] - px[u], by = py[d] - py[u], bz = pz[d] - pz[u];
                float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
                float len = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
                if (len < 1e-7f) { cx = 0; cy = 0; cz = 1; len = 1; }
                // Point the normal away from the back (+z).
                float sign = cz < 0 ? -1f : 1f;
                nx[k] = cx / len * sign; ny[k] = cy / len * sign; nz[k] = cz / len * sign;
            }
        for (int j = 0; j < nv - 1; j++)
            for (int i = 0; i < nu - 1; i++) {
                float u0 = i / (float) (nu - 1), u1 = (i + 1) / (float) (nu - 1), v0 = j / (float) (nv - 1), v1 = (j + 1) / (float) (nv - 1);
                int a = j * nu + i, b = a + 1, c = a + nu + 1, d = a + nu;
                // Outside (seen from behind the player).
                face(pose, out, light, color, overlay, a, b, c, d, HALF_THICKNESS, (11 - 10 * u0) / 64f, (11 - 10 * u1) / 64f, (1 + 16 * v0) / 32f, (1 + 16 * v1) / 32f, 1f);
                // Inside (against the back).
                face(pose, out, light, color, overlay, a, d, c, b, -HALF_THICKNESS, (12 + 10 * u0) / 64f, (12 + 10 * u1) / 64f, (1 + 16 * v0) / 32f, (1 + 16 * v1) / 32f, -1f);
            }
        for (int j = 0; j < nv - 1; j++) {
            float v0 = (1 + 16 * j / (float) (nv - 1)) / 32f, v1 = (1 + 16 * (j + 1) / (float) (nv - 1)) / 32f;
            edge(pose, out, light, color, overlay, j * nu, (j + 1) * nu, 0f / 64f, 1f / 64f, v0, v1, true);
            edge(pose, out, light, color, overlay, j * nu + nu - 1, (j + 1) * nu + nu - 1, 11f / 64f, 12f / 64f, v0, v1, false);
        }
        for (int i = 0; i < nu - 1; i++) {
            float u0 = (11 + 10 * i / (float) (nu - 1)) / 64f, u1 = (11 + 10 * (i + 1) / (float) (nu - 1)) / 64f;
            int a = (nv - 1) * nu + i;
            edgeAcross(pose, out, light, color, overlay, a, a + 1, u0, u1, 0f, 1f / 32f);
        }
    }

    /** Catmull-Rom interpolation of one coordinate (0 x, 1 y, 2 z) of the cloth grid at fractional (gu, gv). */
    private static float sample(ClothSim sim, int axis, float gu, float gv) {
        int c = Math.min((int) gu, ClothSim.COLUMNS - 2), r = Math.min((int) gv, ClothSim.ROWS - 2);
        float tu = gu - c, tv = gv - r;
        return spline(sampleRow(sim, axis, c, r - 1, tu), sampleRow(sim, axis, c, r, tu),
                sampleRow(sim, axis, c, r + 1, tu), sampleRow(sim, axis, c, r + 2, tu), tv);
    }

    private static float sampleRow(ClothSim sim, int axis, int c, int row, float t) {
        row = Math.clamp(row, 0, ClothSim.ROWS - 1);
        return spline(get(sim, axis, c - 1, row), get(sim, axis, c, row), get(sim, axis, c + 1, row), get(sim, axis, c + 2, row), t);
    }

    private static float get(ClothSim sim, int axis, int c, int r) {
        c = Math.clamp(c, 0, ClothSim.COLUMNS - 1);
        return axis == 0 ? sim.x(c, r) : axis == 1 ? sim.y(c, r) : sim.z(c, r);
    }

    private static float spline(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t, t3 = t2 * t;
        return 0.5f * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }

    private static void face(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, int a, int b, int c, int d, float offset,
                             float u0, float u1, float v0, float v1, float facing) {
        vertex(pose, out, light, color, overlay, a, offset, u0, v0, facing);
        vertex(pose, out, light, color, overlay, b, offset, u1, v0, facing);
        vertex(pose, out, light, color, overlay, c, offset, u1, v1, facing);
        vertex(pose, out, light, color, overlay, d, offset, u0, v1, facing);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, int k, float offset, float u, float v, float facing) {
        out.addVertex(pose, px[k] + nx[k] * offset, py[k] + ny[k] * offset, pz[k] + nz[k] * offset)
                .setColor(color).setUv(u, v).setOverlay(overlay).setLight(light)
                .setNormal(pose, nx[k] * facing, ny[k] * facing, nz[k] * facing);
    }

    /** A side edge between two points down the cloth: joins the outside and inside faces. */
    private static void edge(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, int a, int b, float u0, float u1, float v0, float v1, boolean left) {
        float sx = left ? -1f : 1f;
        corner(pose, out, light, color, overlay, a, HALF_THICKNESS, u0, v0, sx);
        corner(pose, out, light, color, overlay, b, HALF_THICKNESS, u0, v1, sx);
        corner(pose, out, light, color, overlay, b, -HALF_THICKNESS, u1, v1, sx);
        corner(pose, out, light, color, overlay, a, -HALF_THICKNESS, u1, v0, sx);
    }

    private static void edgeAcross(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, int a, int b, float u0, float u1, float v0, float v1) {
        corner(pose, out, light, color, overlay, a, HALF_THICKNESS, u0, v0, 0f);
        corner(pose, out, light, color, overlay, b, HALF_THICKNESS, u1, v0, 0f);
        corner(pose, out, light, color, overlay, b, -HALF_THICKNESS, u1, v1, 0f);
        corner(pose, out, light, color, overlay, a, -HALF_THICKNESS, u0, v1, 0f);
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer out, int light, int color, int overlay, int k, float offset, float u, float v, float sideX) {
        out.addVertex(pose, px[k] + nx[k] * offset, py[k] + ny[k] * offset, pz[k] + nz[k] * offset)
                .setColor(color).setUv(u, v).setOverlay(overlay).setLight(light)
                .setNormal(pose, sideX == 0f ? 0f : sideX, sideX == 0f ? 1f : 0f, 0f);
    }

    private static float wrap(float degrees) {
        degrees %= 360f;
        if (degrees >= 180f) degrees -= 360f;
        if (degrees < -180f) degrees += 360f;
        return degrees;
    }
}
