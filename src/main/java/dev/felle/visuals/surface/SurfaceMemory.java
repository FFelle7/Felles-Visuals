package dev.felle.visuals.surface;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.pvp.IronArena;
import dev.felle.visuals.world.WorldLight;
import dev.felle.visuals.world.WorldMesh;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Surface memory: the ground remembers what happened on it. Rain darkens and wets exposed ground and
 * fills temporary puddles that ripple; feet leave prints in soft, wet or snowy ground; hard
 * landings crack it; explosions and lightning leave scorch marks that cool and fade. Everything is drawn
 * in bounded batches. Wet surfaces keep local history and shallow puddles use their own water material.
 */
public final class SurfaceMemory {
    private static final RenderType DECALS = RenderTypes.entityShadow(Identifier.fromNamespaceAndPath("fellesvisuals", "textures/effect/decals.png"));
    private static final int RADIUS = 22, SIDE = RADIUS * 2 + 1;
    private static final DecalPool POOL = new DecalPool(640);
    private static final WorldMesh MESH = new WorldMesh(SIDE * SIDE * 7 + 900, true);
    private static final SurfaceWeatherState HISTORY = new SurfaceWeatherState(8192);
    // Puddle geometry and its GPU binding are created only after a surface actually gets wet.
    private static PuddleRenderer puddleRenderer;
    private static final Map<Integer, Track> TRACKS = new HashMap<>();
    private static final Set<Integer> BOLTS = new HashSet<>();

    // Ground cache around the player: top surface height (NaN = none), light, flags.
    private static final float[] groundY = new float[SIDE * SIDE], groundLight = new float[SIDE * SIDE];
    private static final float[] groundWet = new float[SIDE * SIDE];
    private static final byte[] precipitation = new byte[SIDE * SIDE];
    private static final boolean[] flat = new boolean[SIDE * SIDE];
    private static int originX, originY, originZ, rebuildTicks;
    private static float wetness;
    private static ClientLevel trackedLevel;

    private static final class Track {
        double x, z, travelled, airPeak;
        boolean right, wasOnGround = true;
    }

    private SurfaceMemory() {}

    private static float lastFogEnd;
    /** Diagnostics for the development smoke test. */
    public static float lastFogEnd() { return lastFogEnd; }
    public static float wetness() { return wetness; }

    /** Development smoke test only: skip the minute of rain it takes the ground to get wet. */
    public static void forceWetness(float wet) {
        HISTORY.force(wet); wetness = wet;
        java.util.Arrays.fill(groundWet, wet);
    }
    public static boolean hasReflectivePuddles() {
        var s = FellesVisualsClient.settings();
        return s.surfaceMemory && s.puddles && s.puddleCoverage > 0 && s.puddleReflection > 0
                && puddleRenderer != null && puddleRenderer.hasGeometry();
    }
    /** Nearest wet support plane eligible for a puddle reflection. */
    public static double reflectionPlane(double x, double y, double z) {
        if (!hasReflectivePuddles()) return Double.NaN;
        double best=Double.POSITIVE_INFINITY, result=Double.NaN;
        for(int dz=-RADIUS;dz<=RADIUS;dz++) for(int dx=-RADIUS;dx<=RADIUS;dx++) {
            int i=(dz+RADIUS)*SIDE+dx+RADIUS; float h=groundY[i];
            if(!Float.isFinite(h) || !flat[i] || groundWet[i]<.15f || y-h<.05 || y-h>16) continue;
            double xx=originX+dx+.5-x, zz=originZ+dz+.5-z, dy=y-h;
            double d=xx*xx+zz*zz+dy*dy*.1;
            if(d<best) {best=d;result=h+.005;}
        }
        return result;
    }
    // The ground grid as the wet reflection pass reads it.
    private static long gridVersion;
    static int gridSide() { return SIDE; }
    static int gridRadius() { return RADIUS; }
    static long gridVersion() { return gridVersion; }
    static int gridMinX() { return originX - RADIUS; }
    static int gridMinZ() { return originZ - RADIUS; }
    static int gridBaseY() { return originY; }

    /** Per column: surface height (two bytes, 1/256 block above originY - 128), wetness, and whether it can hold water. */
    static void writeGrid(java.nio.ByteBuffer out) {
        for (int i = 0; i < SIDE * SIDE; i++) {
            float y = groundY[i];
            boolean valid = Float.isFinite(y) && flat[i];
            int height = valid ? Math.clamp(Math.round((y - originY + 128f) * 256f), 0, 65535) : 0;
            out.put((byte) height).put((byte) (height >> 8)).put((byte) Math.round(Math.clamp(valid ? groundWet[i] : 0f, 0f, 1f) * 255f)).put((byte) (valid ? 255 : 0));
        }
    }

    public static int puddleQuadCount() { return puddleRenderer == null ? 0 : puddleRenderer.quadCount(); }

    /** Resource reload retries a failed material without disturbing local weather history. */
    public static void resetResources() { puddleRenderer = null; }

    /** Supporting terrain updates invalidate local state and any marks resting on the changed column. */
    public static void onBlockChanged(BlockPos pos) {
        if (trackedLevel == null) return;
        HISTORY.invalidate(pos.getX(), pos.getZ());
        int dx = pos.getX() - originX, dz = pos.getZ() - originZ;
        if (Math.abs(dx) <= RADIUS && Math.abs(dz) <= RADIUS) {
            int index = (dz + RADIUS) * SIDE + dx + RADIUS;
            groundY[index] = Float.NaN; groundWet[index] = 0;
            gridVersion++;
            rebuildTicks = 5;
            for (int i = 0; i < POOL.capacity(); i++) {
                if (Math.abs(POOL.x[i] - pos.getX() - 0.5) <= POOL.halfW[i] + 0.71
                        && Math.abs(POOL.z[i] - pos.getZ() - 0.5) <= POOL.halfL[i] + 0.71
                        && Math.abs(POOL.y[i] - pos.getY() - 1) < 1.1) POOL.life[i] = 0;
            }
        }
    }

    /** Preserve actual fog distance for the existing development diagnostics. */
    public static void captureFog(net.minecraft.client.renderer.fog.FogData fog) {
        if (fog == null) return;
        lastFogEnd = fog.environmentalEnd;
    }

    /** Release the previous level even if a failed surface callback cannot tick again. */
    public static void resetLevel() {
        trackedLevel = null;
        POOL.clear(); TRACKS.clear(); BOLTS.clear(); HISTORY.clear();
        java.util.Arrays.fill(groundY, Float.NaN);
        java.util.Arrays.fill(groundWet, 0);
        wetness = lastFogEnd = 0;
        rebuildTicks = 5;
        gridVersion++;
        puddleRenderer = null;
    }

    public static void tick(Minecraft client) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        if (level != trackedLevel) {
            resetLevel();
            trackedLevel = level;
        }
        if (!s.surfaceMemory || level == null || client.player == null) return;
        long now = System.currentTimeMillis();
        BlockPos feet = client.player.blockPosition();
        if (++rebuildTicks >= 5 || Math.abs(feet.getX() - originX) > 1 || Math.abs(feet.getY() - originY) > 1 || Math.abs(feet.getZ() - originZ) > 1) {
            rebuildTicks = 0;
            rebuildGround(level, feet);
        }
        updateWeather(level, s);
        gridVersion++;
        trackPlayers(level, s, now);
        if (s.scorchMarks) trackLightning(level, now);
        rainImpacts(level, s, now);
    }

    // ------------------------------------------------------------------ weather on the ground

    private static void updateWeather(ClientLevel level, SkySettings s) {
        float rain = level.getRainLevel(1f);
        HISTORY.advance(0.05f);
        float wetSum = 0;
        int valid = 0;
        for (int dz = -RADIUS; dz <= RADIUS; dz++) for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            int i = (dz + RADIUS) * SIDE + dx + RADIUS;
            if (Float.isNaN(groundY[i])) continue;
            int x = originX + dx, z = originZ + dz;
            HISTORY.observe(x, groundY[i], z, precipitation[i] != 0,
                    precipitation[i] == 1 ? rain : 0,
                    s.surfaceFillSpeed, s.surfaceDrySpeed, s.surfaceDuration);
            groundWet[i] = HISTORY.wetness(x, groundY[i], z);
            wetSum += groundWet[i]; valid++;
        }
        wetness = valid == 0 ? 0 : wetSum / valid;
    }

    private static void rebuildGround(ClientLevel level, BlockPos feet) {
        originX = feet.getX();
        originY = feet.getY();
        originZ = feet.getZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = -RADIUS; dz <= RADIUS; dz++)
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                int index = (dz + RADIUS) * SIDE + dx + RADIUS, x = originX + dx, z = originZ + dz;
                groundY[index] = Float.NaN;
                groundWet[index] = 0; precipitation[index] = 0;
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                if (Math.abs(top - feet.getY()) > 12) continue;
                BlockState state = level.getBlockState(pos.set(x, top, z));
                if (state.is(BlockTags.LEAVES) || !state.getFluidState().isEmpty()) continue;
                VoxelShape shape = state.getCollisionShape(level, pos);
                if (shape.isEmpty()) continue;
                double height = shape.max(net.minecraft.core.Direction.Axis.Y);
                if (height < 0.4 || height > 1.0) continue;
                groundY[index] = (float) (top + height);
                flat[index] = height == 1.0 && state.isFaceSturdy(level, pos, net.minecraft.core.Direction.UP);
                groundLight[index] = WorldLight.at(level, pos.set(x, top + 1, z));
                if (level.canHaveWeather() && level.canSeeSky(pos)) {
                    Biome.Precipitation type = level.getPrecipitationAt(pos);
                    precipitation[index] = type == Biome.Precipitation.RAIN ? (byte) 1 : type == Biome.Precipitation.SNOW ? (byte) 2 : 0;
                }
            }
    }

    private static float ground(int dx, int dz) {
        if (Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS) return Float.NaN;
        return groundY[(dz + RADIUS) * SIDE + dx + RADIUS];
    }

    private static float localWet(int x, float height, int z) { return HISTORY.wetness(x, height, z); }

    private static void rainImpacts(ClientLevel level, SkySettings s, long now) {
        float rain = level.getRainLevel(1f);
        boolean rings = s.premiumPrecipitation, drops = s.rainSplashes;
        if (rain < 0.05f || s.rainSplashAmount <= 0 || !rings && !drops) return;
        var random = level.getRandom();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Dozens of impacts a tick near you, thinning out toward the edge of the grid: each is a few drops and a ring.
        int attempts = Math.round(40 * Math.min(2f, s.rainSplashAmount));
        float chance = Math.min(1f, rain * 0.6f);
        for (int n = 0; n < attempts; n++) {
            if (random.nextFloat() > chance) continue;
            int dx = random.nextInt(9) + random.nextInt(9) - 8, dz = random.nextInt(9) + random.nextInt(9) - 8;
            int i = (dz + RADIUS) * SIDE + dx + RADIUS;
            if (Float.isNaN(groundY[i]) || precipitation[i] != 1) continue;
            int x = originX + dx, z = originZ + dz;
            double px = x + 0.1 + random.nextDouble() * 0.8, pz = z + 0.1 + random.nextDouble() * 0.8;
            if (drops) dev.felle.visuals.weather.RainSplashes.groundHit(px, groundY[i] + 0.004, pz, groundLight[i]);
            if (rings && flat[i] && random.nextInt(3) == 0) {
                var block = level.getBlockState(pos.set(x, (int) Math.floor(groundY[i] - 0.01f), z));
                int rgb = block.is(BlockTags.DIRT) || block.is(BlockTags.SAND) ? 0xB2A38D : 0xD5DEE4;
                float reach = 0.16f + random.nextFloat() * 0.1f;
                POOL.add(DecalPool.RIPPLE, px, groundY[i] + 0.007, pz, 0, reach, reach,
                        tint(rgb, groundLight[i], 0.42f), now, 380 + random.nextInt(260), false);
            }
        }
    }

    // ------------------------------------------------------------------ footprints and landings

    private static void trackPlayers(ClientLevel level, SkySettings s, long now) {
        Player self = Minecraft.getInstance().player;
        Set<Integer> seen = new HashSet<>();
        for (Player player : level.players()) {
            if (player.isSpectator() || player.isPassenger() || player.distanceToSqr(self) > 48 * 48) continue;
            seen.add(player.getId());
            Track track = TRACKS.computeIfAbsent(player.getId(), id -> {
                Track t = new Track();
                t.x = player.getX(); t.z = player.getZ(); t.airPeak = player.getY();
                return t;
            });
            double dx = player.getX() - track.x, dz = player.getZ() - track.z;
            track.x = player.getX();
            track.z = player.getZ();
            boolean onGround = player.onGround();
            double moved = Math.sqrt(dx * dx + dz * dz);
            if (moved > 4) moved = 0; // teleport
            if (onGround) {
                track.travelled += moved;
                float stride = player.isSprinting() ? 1.05f : player.isShiftKeyDown() ? 0.55f : 0.8f;
                if (track.travelled >= stride) {
                    track.travelled = 0;
                    float yaw = (float) Math.atan2(-dx, dz);
                    if (s.footprints) step(level, player, yaw, track.right, now, s);
                    track.right = !track.right;
                }
                if (!track.wasOnGround) {
                    double fall = track.airPeak - player.getY();
                    if (fall > 3.5 && s.scorchMarks) landing(level, player, (float) fall, now, s);
                }
                track.airPeak = player.getY();
            } else track.airPeak = Math.max(track.airPeak, player.getY());
            track.wasOnGround = onGround;
        }
        TRACKS.keySet().retainAll(seen);
    }

    private static void step(ClientLevel level, Player player, float yaw, boolean right, long now, SkySettings s) {
        BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
        BlockState state = level.getBlockState(below);
        VoxelShape shape = state.getCollisionShape(level, below);
        if (shape.isEmpty()) return;
        double top = below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
        float side = right ? 0.13f : -0.13f;
        double x = player.getX() + Math.cos(yaw) * side, z = player.getZ() + Math.sin(yaw) * side;
        float light = WorldLight.at(level, below.above());
        if (s.ironArena && s.arenaRipples && IronArena.isFloor(below)) {
            POOL.add(DecalPool.RIPPLE, x, top + 0.004, z, 0, 0.55f, 0.55f, tint(0xDDE3EA, light, 0.55f), now, 1100, false);
            return;
        }
        boolean snowy = state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW);
        boolean soft = state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
                || state.is(Blocks.MUD) || state.is(Blocks.SOUL_SAND) || state.is(Blocks.SOUL_SOIL) || state.is(Blocks.FARMLAND)
                || state.is(Blocks.DIRT_PATH) || state.is(Blocks.MUDDY_MANGROVE_ROOTS);
        boolean wet = localWet(below.getX(), (float) top, below.getZ()) > 0.3f;
        int rgb;
        float alpha;
        long life;
        if (snowy) { rgb = 0x6A7890; alpha = 0.55f; life = 90_000; }
        else if (soft) { rgb = wet ? 0x16120E : 0x2C231A; alpha = wet ? 0.55f : 0.42f; life = wet ? 45_000 : 30_000; }
        else if (wet) { rgb = 0x0E1216; alpha = 0.32f; life = 14_000; }
        else return;
        float half = player.isBaby() ? 0.6f : 1f;
        // Minecraft's original footprint particle is a square, pixelated tile.
        POOL.add(DecalPool.FOOTPRINT, x, top + 0.004, z, yaw, 0.18f * half, 0.18f * half, tint(rgb, light, alpha), now,
                Math.round(life * s.surfaceDuration), right);
    }

    private static void landing(ClientLevel level, Player player, float fall, long now, SkySettings s) {
        BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
        VoxelShape shape = level.getBlockState(below).getCollisionShape(level, below);
        if (shape.isEmpty()) return;
        double top = below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
        float light = WorldLight.at(level, below.above());
        float size = 0.45f + Math.min(fall, 24f) * 0.05f;
        if (s.ironArena && IronArena.isFloor(below)) {
            if (!s.arenaRipples) return;
            POOL.add(DecalPool.RIPPLE, player.getX(), top + 0.004, player.getZ(), 0, size * 2.2f, size * 2.2f, tint(0xE6EBF0, light, 0.7f), now, 1600, false);
            return;
        }
        float angle = (float) (Math.random() * Math.PI * 2);
        POOL.add(DecalPool.CRACK, player.getX(), top + 0.004, player.getZ(), angle, size, size, tint(0x17130F, light, 0.6f), now,
                Math.round(45_000 * s.surfaceDuration), false);
    }

    // ------------------------------------------------------------------ scorch

    private static void trackLightning(ClientLevel level, long now) {
        Set<Integer> present = new HashSet<>();
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof LightningBolt bolt)) continue;
            present.add(bolt.getId());
            if (BOLTS.add(bolt.getId())) scorch(level, bolt.position(), 1.4f, now);
        }
        BOLTS.retainAll(present);
    }

    public static void onExplosion(ClientLevel level, Vec3 center, float radius) {
        SkySettings s = FellesVisualsClient.settings();
        if (!s.surfaceMemory || !s.scorchMarks || level == null) return;
        long now = System.currentTimeMillis();
        float size = Math.clamp(radius * 0.85f, 0.8f, 4.5f);
        scorch(level, center, size, now);
        var random = level.getRandom();
        int satellites = 3 + Math.round(radius);
        for (int i = 0; i < satellites; i++) {
            double angle = random.nextDouble() * Math.PI * 2, distance = radius * (0.4 + random.nextDouble() * 0.6);
            scorch(level, center.add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance), size * (0.25f + random.nextFloat() * 0.25f), now);
        }
    }

    private static void scorch(ClientLevel level, Vec3 at, float size, long now) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(at).mutable();
        for (int i = 0; i < 8; i++) {
            BlockState state = level.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (!shape.isEmpty()) {
                double top = pos.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                float light = WorldLight.at(level, pos.above());
                float angle = (float) (Math.random() * Math.PI * 2);
                long life = Math.round(120_000 * FellesVisualsClient.settings().surfaceDuration);
                POOL.add(DecalPool.SCORCH, at.x, top + 0.004, at.z, angle, size, size, tint(0x0C0A08, light, 0.85f), now, life, false);
                // A hot core that glows and cools over a few seconds.
                POOL.add(DecalPool.EMBER, at.x, top + 0.006, at.z, angle, size * 0.7f, size * 0.7f, ARGB.color(220, 0xFF6A1E), now, 4500, false);
                return;
            }
            pos.move(0, -1, 0);
        }
    }

    private static int tint(int rgb, float light, float alpha) {
        int r = Math.round(((rgb >> 16) & 255) * light), g = Math.round(((rgb >> 8) & 255) * light), b = Math.round((rgb & 255) * light);
        return ARGB.color(Math.round(Math.clamp(alpha, 0f, 1f) * 255), Math.min(255, r), Math.min(255, g), Math.min(255, b));
    }

    // ------------------------------------------------------------------ drawing

    public static void render(LevelRenderContext context) {
        SkySettings s = FellesVisualsClient.settings();
        ClientLevel level = Minecraft.getInstance().level;
        if (!s.surfaceMemory || level == null) return;
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null) return;
        long now = System.currentTimeMillis();
        double cx = camera.pos.x, cy = camera.pos.y, cz = camera.pos.z;
        MESH.clear();
        if (puddleRenderer != null) puddleRenderer.clear();
        drawGround(s, level, cx, cy, cz);
        for (int i = 0; i < POOL.capacity(); i++) {
            float alpha = POOL.alpha(i, now);
            if (alpha <= 0.003f) continue;
            float scale = POOL.scale(i, now);
            int base = POOL.color[i];
            int color = ARGB.color(Math.round(ARGB.alpha(base) * alpha), base & 0xFFFFFF);
            float u0 = cellU(POOL.type[i]), v0 = cellV(POOL.type[i]), u1 = u0 + CELL_U, v1 = v0 + CELL_V;
            if (POOL.mirrored[i]) { float t = u0; u0 = u1; u1 = t; }
            boolean flipV = POOL.type[i] == DecalPool.FOOTPRINT;
            MESH.flat((float) (POOL.x[i] - cx), (float) (POOL.y[i] - cy), (float) (POOL.z[i] - cz),
                    POOL.halfW[i] * scale, POOL.halfL[i] * scale, POOL.yaw[i], u0, flipV ? v1 : v0, u1, flipV ? v0 : v1, color);
        }
        if (MESH.vertices() > 0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), DECALS, MESH);
        if (puddleRenderer != null) puddleRenderer.submit(context);
    }

    private static void drawGround(SkySettings s, ClientLevel level, double cx, double cy, double cz) {
        float rain = level.getRainLevel(1f);
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int dz = -RADIUS; dz <= RADIUS; dz++)
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                int index = (dz + RADIUS) * SIDE + dx + RADIUS;
                float y = groundY[index];
                if (Float.isNaN(y)) continue;
                float wet = groundWet[index];
                if (wet <= 0.02f || !flat[index]) continue;
                int x = originX + dx, z = originZ + dz;
                float px = (float) (x + 0.5 - cx), pz = (float) (z + 0.5 - cz), py = (float) (y + 0.003 - cy);
                float fade = 1f - smooth(RADIUS - 4, RADIUS, (float) Math.sqrt(px * px + pz * pz));
                if (fade <= 0f) continue;
                float light = groundLight[index];
                int c = ARGB.color(Math.round(255 * 0.28f * wet * fade), 0x05070A);
                MESH.flat(px, py, pz, 0.5f, 0.5f, 0f, cellU(DecalPool.WET) + INSET, cellV(DecalPool.WET) + INSET,
                        cellU(DecalPool.WET) + CELL_U - INSET, cellV(DecalPool.WET) + CELL_V - INSET, c);
                if (wet < 0.18f || !s.puddles || s.puddleCoverage <= 0) continue;
                if (s.ironArena && IronArena.isFloor(probe.set(x, (int) Math.floor(y - 0.01f), z))) continue;
                if (puddleRenderer == null) puddleRenderer = new PuddleRenderer(SIDE * SIDE);
                float west = waterNeighbor(dx - 1, dz, y), east = waterNeighbor(dx + 1, dz, y);
                float north = waterNeighbor(dx, dz - 1, y), south = waterNeighbor(dx, dz + 1, y);
                int raised = (ground(dx - 1, dz) > y ? 1 : 0) + (ground(dx + 1, dz) > y ? 1 : 0)
                        + (ground(dx, dz - 1) > y ? 1 : 0) + (ground(dx, dz + 1) > y ? 1 : 0);
                float retention = 0.96f + SurfaceWeatherState.patch(x + 0.5, z + 0.5) * 0.04f;
                puddleRenderer.cell(x, y, z, cx, cy, cz, light, Math.min(1, wet * retention + raised * 0.045f), rain, s,
                        Math.min(west, Math.min(north, waterNeighbor(dx - 1, dz - 1, y))),
                        Math.min(west, Math.min(south, waterNeighbor(dx - 1, dz + 1, y))),
                        Math.min(east, Math.min(south, waterNeighbor(dx + 1, dz + 1, y))),
                        Math.min(east, Math.min(north, waterNeighbor(dx + 1, dz - 1, y))));
            }
    }

    private static float waterNeighbor(int dx, int dz, float y) {
        if (Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS) return 0;
        int i = (dz + RADIUS) * SIDE + dx + RADIUS;
        return flat[i] && groundY[i] == y ? 1 : 0;
    }

    private static final float CELL_U = 0.25f, CELL_V = 0.5f, INSET = 0.004f;
    private static float cellU(int type) { return (type % 4) * CELL_U; }
    private static float cellV(int type) { return (type / 4) * CELL_V; }

    private static float smooth(float a, float b, float x) {
        float t = Math.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    static float hash(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xFFFFFF) / (float) 0x1000000;
    }
}
