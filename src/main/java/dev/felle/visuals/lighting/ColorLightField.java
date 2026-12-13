package dev.felle.visuals.lighting;

import dev.felle.visuals.FellesVisualsClient;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Coloured block light, client side. For every chunk section near a light, each colour channel is flooded
 * from the light sources exactly like vanilla block light (minus one per block, plus the block's light
 * dampening; opaque blocks stop it), so colour never passes through walls and reaches as far as the light
 * does. Results are per-block RGB levels that the terrain mesher reads while baking vertex colours.
 * Sections are recomputed within a time budget each tick, and immediately when a light block changes.
 */
public final class ColorLightField {
    private static final int MARGIN = 15, SIZE = 16 + MARGIN * 2, VOLUME = SIZE * SIZE * SIZE;
    /** Per section: 4096 cells x RGB levels (0..15) packed as r | g << 4 | b << 8 in a short. Read from mesh threads. */
    private static final Map<Long, short[]> FIELDS = new ConcurrentHashMap<>();
    private static final LinkedHashSet<Long> QUEUE = new LinkedHashSet<>();
    /** Sections touched by block changes since the last tick: recomputed first, each only once. */
    private static final LinkedHashSet<Long> PRIORITY = new LinkedHashSet<>();
    private static ClientLevel trackedLevel;
    private static boolean wasEnabled;
    private static float lastStrength = -1;

    // Scratch buffers (main thread only).
    private static final byte[] dampening = new byte[VOLUME];
    private static final byte[][] levels = {new byte[VOLUME], new byte[VOLUME], new byte[VOLUME]};
    private static final IntArrayList[] buckets = new IntArrayList[16];
    static {
        for (int i = 0; i < buckets.length; i++) buckets[i] = new IntArrayList();
    }

    private ColorLightField() {}

    /** RGB light levels (0..15 each, packed r | g << 4 | b << 8) at a block, or 0 when uncoloured. Thread-safe. */
    public static int at(int x, int y, int z) {
        short[] field = FIELDS.get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        return field == null ? 0 : field[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)] & 0xFFF;
    }

    public static boolean active() { return !FIELDS.isEmpty() && FellesVisualsClient.settings().coloredLights; }

    public static void tick(Minecraft client) {
        var s = FellesVisualsClient.settings();
        ClientLevel level = client.level;
        if (level != trackedLevel) { FIELDS.clear(); QUEUE.clear(); PRIORITY.clear(); trackedLevel = level; }
        boolean enabled = s.coloredLights && level != null;
        if (enabled != wasEnabled || (enabled && Math.abs(s.coloredLightStrength - lastStrength) > 0.001f)) {
            // Turning it on/off or changing strength re-bakes every visible chunk.
            wasEnabled = enabled;
            lastStrength = s.coloredLightStrength;
            if (!enabled) FIELDS.clear();
            if (level != null && client.player != null) {
                int d = client.options.getEffectiveRenderDistance();
                SectionPos c = SectionPos.of(client.player.blockPosition());
                level.setSectionRangeDirty(c.x() - d, level.getMinSectionY(), c.z() - d, c.x() + d, level.getMaxSectionY(), c.z() + d);
            }
            if (enabled) queueAround(client);
        }
        if (!enabled) return;
        // Block changes first (a lamp switching recolours within one tick), within a time cap; leftovers wait.
        long priorityDeadline = System.nanoTime() + 6_000_000L;
        while (!PRIORITY.isEmpty() && System.nanoTime() < priorityDeadline) {
            long key = PRIORITY.iterator().next();
            PRIORITY.remove(key);
            QUEUE.remove(key);
            if (recompute(level, SectionPos.x(key), SectionPos.y(key), SectionPos.z(key)))
                level.setSectionDirtyWithNeighbors(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
        }
        long deadline = System.nanoTime() + 2_000_000L; // 2 ms per tick
        while (!QUEUE.isEmpty() && System.nanoTime() < deadline) {
            long key = QUEUE.iterator().next();
            QUEUE.remove(key);
            if (recompute(level, SectionPos.x(key), SectionPos.y(key), SectionPos.z(key)))
                level.setSectionDirtyWithNeighbors(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key));
        }
    }

    private static void queueAround(Minecraft client) {
        if (client.player == null) return;
        int distance = client.options.getEffectiveRenderDistance();
        SectionPos center = SectionPos.of(client.player.blockPosition());
        for (int dx = -distance; dx <= distance; dx++)
            for (int dz = -distance; dz <= distance; dz++)
                queueChunk(client.level, center.x() + dx, center.z() + dz);
    }

    /** A chunk arrived: every section that has (or is near) a light gets coloured. */
    public static void queueChunk(ClientLevel level, int chunkX, int chunkZ) {
        if (level == null || !FellesVisualsClient.settings().coloredLights || !level.hasChunk(chunkX, chunkZ)) return;
        var chunk = level.getChunk(chunkX, chunkZ);
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.getLightEmission() > 0)) continue;
            int sy = level.getSectionYFromSectionIndex(index);
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
                QUEUE.add(SectionPos.asLong(chunkX + dx, sy + dy, chunkZ + dz));
        }
    }

    public static void unloadChunk(int chunkX, int chunkZ) {
        FIELDS.keySet().removeIf(key -> SectionPos.x(key) == chunkX && SectionPos.z(key) == chunkZ);
    }

    /** A block changed: if it is or was a light (or changes how light passes), recolour around it right now. */
    public static void onBlockChanged(ClientLevel level, BlockPos pos, BlockState old, BlockState current) {
        if (!FellesVisualsClient.settings().coloredLights || level == null) return;
        if (old.getLightEmission() == current.getLightEmission() && old.getLightDampening() == current.getLightDampening()
                && old.isSolidRender() == current.isSolidRender() && old.getBlock() == current.getBlock()) return;
        if (old.getLightEmission() == 0 && current.getLightEmission() == 0 && !hasLightNear(pos)) return;
        // Only mark: a /fill, an explosion or WorldEdit changes thousands of blocks at once, and each section
        // must be recomputed once, not once per block. The next tick handles these before anything else.
        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
            PRIORITY.add(SectionPos.asLong(sx + dx, sy + dy, sz + dz));
    }

    /** True when all six neighbours inside this section are the same fluid (an interior lava block). */
    private static boolean buried(LevelChunkSection section, int x, int y, int z, BlockState state) {
        if (x == 0 || y == 0 || z == 0 || x == 15 || y == 15 || z == 15) return false;
        var fluid = state.getFluidState().getType();
        return section.getBlockState(x + 1, y, z).getFluidState().getType() == fluid && section.getBlockState(x - 1, y, z).getFluidState().getType() == fluid
                && section.getBlockState(x, y + 1, z).getFluidState().getType() == fluid && section.getBlockState(x, y - 1, z).getFluidState().getType() == fluid
                && section.getBlockState(x, y, z + 1).getFluidState().getType() == fluid && section.getBlockState(x, y, z - 1).getFluidState().getType() == fluid;
    }

    private static boolean hasLightNear(BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++)
            if (FIELDS.containsKey(SectionPos.asLong((pos.getX() >> 4) + dx, (pos.getY() >> 4) + dy, (pos.getZ() >> 4) + dz))) return true;
        return false;
    }

    /** Recomputes one section; returns true when its colours changed (so its mesh must be rebuilt). */
    static boolean recompute(ClientLevel level, int sx, int sy, int sz) {
        long key = SectionPos.asLong(sx, sy, sz);
        int ox = (sx << 4) - MARGIN, oy = (sy << 4) - MARGIN, oz = (sz << 4) - MARGIN;
        List<int[]> sources = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Sources: light blocks in the 3x3x3 sections around (those can reach this one).
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                int cx = sx + dx, cz = sz + dz;
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunk(cx, cz);
                for (int dy = -1; dy <= 1; dy++) {
                    int index = level.getSectionIndexFromSectionY(sy + dy);
                    if (index < 0 || index >= chunk.getSectionsCount()) continue;
                    LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir() || !section.maybeHas(state -> state.getLightEmission() > 0)) continue;
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        int emission = state.getLightEmission();
                        if (emission <= 0) continue;
                        // Inside a lava lake every block glows; only its surface and edges matter for light.
                        if (!state.getFluidState().isEmpty() && buried(section, x, y, z, state)) continue;
                        int bx = (cx << 4) + x, by = ((sy + dy) << 4) + y, bz = (cz << 4) + z;
                        int lx = bx - ox, ly = by - oy, lz = bz - oz;
                        if (lx < 0 || ly < 0 || lz < 0 || lx >= SIZE || ly >= SIZE || lz >= SIZE) continue;
                        int rgb = LightPalette.color(state, level, pos.set(bx, by, bz));
                        sources.add(new int[] {index(lx, ly, lz), emission, rgb});
                    }
                }
            }
        if (sources.isEmpty()) return FIELDS.remove(key) != null;
        java.util.Arrays.fill(dampening, (byte) -1);
        for (byte[] channel : levels) java.util.Arrays.fill(channel, (byte) 0);
        for (int channel = 0; channel < 3; channel++) flood(level, channel, sources, ox, oy, oz, pos);
        short[] field = new short[4096];
        boolean any = false;
        for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++) {
                    int i = index(x + MARGIN, y + MARGIN, z + MARGIN);
                    int packed = levels[0][i] | levels[1][i] << 4 | levels[2][i] << 8;
                    field[(y << 8) | (z << 4) | x] = (short) packed;
                    any |= packed != 0;
                }
        short[] previous = any ? FIELDS.put(key, field) : FIELDS.remove(key);
        return previous == null ? any : !java.util.Arrays.equals(previous, field);
    }

    /** Vanilla-style light flood for one colour channel, highest levels first. */
    private static void flood(ClientLevel level, int channel, List<int[]> sources, int ox, int oy, int oz, BlockPos.MutableBlockPos pos) {
        byte[] values = levels[channel];
        for (IntArrayList bucket : buckets) bucket.clear();
        int shift = channel == 0 ? 16 : channel == 1 ? 8 : 0;
        for (int[] source : sources) {
            int strength = Math.round(source[1] * (((source[2] >> shift) & 255) / 255f));
            if (strength <= values[source[0]]) continue;
            values[source[0]] = (byte) strength;
            buckets[strength].add(source[0]);
        }
        for (int value = 15; value > 1; value--) {
            IntArrayList bucket = buckets[value];
            while (!bucket.isEmpty()) {
                int i = bucket.removeInt(bucket.size() - 1);
                if (values[i] != value) continue;
                int x = i % SIZE, y = i / (SIZE * SIZE), z = (i / SIZE) % SIZE;
                for (int d = 0; d < 6; d++) {
                    int nx = x + (d == 0 ? -1 : d == 1 ? 1 : 0), ny = y + (d == 2 ? -1 : d == 3 ? 1 : 0), nz = z + (d == 4 ? -1 : d == 5 ? 1 : 0);
                    if (nx < 0 || ny < 0 || nz < 0 || nx >= SIZE || ny >= SIZE || nz >= SIZE) continue;
                    int n = index(nx, ny, nz);
                    int damp = dampening(level, n, ox + nx, oy + ny, oz + nz, pos);
                    if (damp >= 15) continue;
                    int next = value - Math.max(1, damp);
                    if (next > values[n]) {
                        values[n] = (byte) next;
                        if (next > 1) buckets[next].add(n);
                    }
                }
            }
        }
    }

    private static int dampening(ClientLevel level, int i, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        byte cached = dampening[i];
        if (cached >= 0) return cached;
        BlockState state = level.getBlockState(pos.set(x, y, z));
        int value = state.getLightEmission() > 0 ? 0 : state.isSolidRender() ? 15 : Math.min(15, state.getLightDampening());
        dampening[i] = (byte) value;
        return value;
    }

    private static int index(int x, int y, int z) { return (y * SIZE + z) * SIZE + x; }
}
