package dev.felle.visuals.lighting;

import dev.felle.visuals.EffectGuard;
import dev.felle.visuals.FellesVisualsClient;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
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
    private static ClientLevel trackedLevel;
    private static Work work;
    private static boolean wasEnabled;
    private static float lastStrength = -1;

    @FunctionalInterface
    interface Loaded { boolean has(int x, int z); }

    @FunctionalInterface
    interface Scan { void visit(int x, int z); }

    /** Client thread only. Mesh workers read only the completed arrays in FIELDS. */
    static final class Work {
        final int firstY, endY;
        final Loaded loaded;
        final LongLinkedOpenHashSet normal = new LongLinkedOpenHashSet();
        final LongLinkedOpenHashSet priority = new LongLinkedOpenHashSet();
        // Ordered subset of priority. A switched lamp must not wait behind hundreds of unrelated wall edits.
        final LongLinkedOpenHashSet emittersChanged = new LongLinkedOpenHashSet();
        private boolean serveOldest;
        // One bit per section that may emit light. Its next flood removes false positives.
        final Long2ObjectOpenHashMap<BitSet> sources = new Long2ObjectOpenHashMap<>();
        private final BitSet[] targets = new BitSet[9];
        private int centerX, centerZ, radius = -1;

        Work(int firstY, int count, Loaded loaded) {
            this.firstY = firstY;
            this.endY = firstY + count;
            this.loaded = loaded;
            for (int i = 0; i < targets.length; i++) targets[i] = new BitSet();
        }

        /** Already resident chunks entering the view need not generate another load event. */
        void cover(int x, int z, int distance, Scan scan) {
            if (radius == distance && centerX == x && centerZ == z) return;
            int low = z - distance, high = z + distance;
            for (int column = x - distance; column <= x + distance; column++) {
                if (column < centerX - radius || column > centerX + radius) {
                    scanRange(column, low, high, scan);
                } else {
                    // Skip the entire overlap, including on diagonal movement and shrink.
                    scanRange(column, low, Math.min(high, centerZ - radius - 1), scan);
                    scanRange(column, Math.max(low, centerZ + radius + 1), high, scan);
                }
            }
            centerX = x;
            centerZ = z;
            radius = distance;
        }

        private void scanRange(int x, int low, int high, Scan scan) {
            for (int z = low; z <= high; z++)
                if (!sources.containsKey(SectionPos.asLong(x, 0, z))) scan.visit(x, z);
        }

        /** A new palette replaces the old one. Null means the column is leaving the client. */
        void replace(int x, int z, BitSet emitters) {
            long column = SectionPos.asLong(x, 0, z);
            BitSet previous = emitters == null ? sources.remove(column) : sources.put(column, emitters);
            if (emitters == null) {
                for (int y = firstY; y < endY; y++) {
                    long key = SectionPos.asLong(x, y, z);
                    normal.remove(key);
                    priority.remove(key);
                    emittersChanged.remove(key);
                }
            } else if (previous == null) previous = emitters;
            else previous.or(emitters);

            // A new wall can block light from a neighbouring column, even if it has no lights
            // of its own. Only targets within one column of BOTH the source and the change
            // can be reached within 15 blocks. The unloaded column may still pass hasChunk.
            for (int sx = x - 1; sx <= x + 1; sx++) for (int sz = z - 1; sz <= z + 1; sz++) {
                BitSet heights = sx == x && sz == z ? previous : sources.get(SectionPos.asLong(sx, 0, sz));
                if (heights == null || heights.isEmpty()) continue;
                for (int tx = Math.max(sx, x) - 1; tx <= Math.min(sx, x) + 1; tx++)
                    for (int tz = Math.max(sz, z) - 1; tz <= Math.min(sz, z) + 1; tz++)
                        targets[(tx - x + 1) * 3 + tz - z + 1].or(heights);
            }
            // Merge all nine source columns before querying or scheduling any one target.
            for (int i = 0; i < targets.length; i++) {
                BitSet heights = targets[i];
                if (heights.isEmpty()) continue;
                int tx = x + i / 3 - 1, tz = z + i % 3 - 1;
                if ((emitters != null || i != 4) && loaded.has(tx, tz)) {
                    for (int start = heights.nextSetBit(0); start >= 0; ) {
                        int end = heights.nextClearBit(start);
                        enqueue(tx, tz, firstY + start, firstY + end - 1, false);
                        start = heights.nextSetBit(end);
                    }
                }
                heights.clear();
            }
        }

        void clearEmitter(int x, int y, int z) {
            BitSet heights = sources.get(SectionPos.asLong(x, 0, z));
            if (heights != null) heights.clear(y - firstY);
        }

        boolean nearEmitter(int x, int y, int z) {
            for (int sx = x - 1; sx <= x + 1; sx++) for (int sz = z - 1; sz <= z + 1; sz++) {
                BitSet heights = sources.get(SectionPos.asLong(sx, 0, sz));
                if (heights == null) continue;
                int first = heights.nextSetBit(Math.max(0, y - firstY - 1));
                if (first >= 0 && first <= y - firstY + 1) return true;
            }
            return false;
        }

        void changed(int x, int y, int z, boolean emitting) {
            if (y < firstY || y >= endY) return;
            if (emitting) {
                long key = SectionPos.asLong(x, 0, z);
                BitSet heights = sources.get(key);
                if (heights == null) sources.put(key, heights = new BitSet());
                heights.set(y - firstY);
            }
            for (int tx = x - 1; tx <= x + 1; tx++) for (int tz = z - 1; tz <= z + 1; tz++)
                if (loaded.has(tx, tz)) enqueue(tx, tz, y, y, true);
        }

        void promoteEmitter(int x, int y, int z) {
            if (y < firstY || y >= endY) return;
            long key = SectionPos.asLong(x, y, z);
            if (priority.contains(key)) emittersChanged.add(key);
        }

        long takePriority() {
            // Carry fairness across ticks even when a single flood consumes the time budget.
            if (!serveOldest && !emittersChanged.isEmpty()) {
                long key = emittersChanged.removeFirstLong();
                priority.remove(key);
                serveOldest = true;
                return key;
            }
            long key = priority.removeFirstLong();
            emittersChanged.remove(key);
            serveOldest = false;
            return key;
        }

        private void enqueue(int x, int z, int low, int high, boolean urgent) {
            for (int sy = Math.max(firstY, low - 1); sy <= Math.min(endY - 1, high + 1); sy++) {
                long key = SectionPos.asLong(x, sy, z);
                if (urgent) {
                    normal.remove(key);
                    priority.add(key);
                } else if (!priority.contains(key)) normal.add(key);
            }
        }
    }

    /** Allocated only for an active flood, never by a disabled chunk or mesh callback. */
    private static final class Scratch {
        final byte[] dampening = new byte[VOLUME];
        final byte[][] levels = {new byte[VOLUME], new byte[VOLUME], new byte[VOLUME]};
        final IntArrayList[] buckets = new IntArrayList[16];
        Scratch() {
            for (int i = 0; i < buckets.length; i++) buckets[i] = new IntArrayList();
        }
    }
    private static Scratch scratch;

    private ColorLightField() {}

    /** RGB light levels (0..15 each, packed r | g << 4 | b << 8) at a block, or 0 when uncoloured. Thread-safe. */
    public static int at(int x, int y, int z) {
        short[] field = FIELDS.get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        return field == null ? 0 : field[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)] & 0xFFF;
    }

    public static boolean active() { return !FIELDS.isEmpty() && FellesVisualsClient.settings().coloredLights; }

    /** Disconnect can end world ticking before the next level check. */
    public static void reset() {
        if (!FIELDS.isEmpty()) FIELDS.clear();
        trackedLevel = null;
        work = null;
        scratch = null;
        wasEnabled = false;
        lastStrength = -1;
    }

    /** A chunk may have arrived for the new level before this callback. */
    public static void onLevelChanged(ClientLevel level) {
        if (trackedLevel != level) reset();
    }

    private static void track(ClientLevel level) {
        if (level == trackedLevel) return;
        reset();
        trackedLevel = level;
        work = new Work(level.getMinSectionY(), level.getSectionsCount(), level::hasChunk);
    }

    private static void failed(RuntimeException error) {
        EffectGuard.COLOR_LIGHT.pause(error, ColorLightField::clearAfterFailure);
    }

    private static void clearAfterFailure() {
        ClientLevel previous = trackedLevel;
        boolean rebake = wasEnabled || !FIELDS.isEmpty();
        reset(); // Also discard partially merged targets and force a full rescan on retry.
        if (previous != null && rebake) {
            Minecraft client = Minecraft.getInstance();
            if (client.level == previous && client.player != null) dirtyVisible(client);
        }
    }

    public static void tick(Minecraft client) {
        if (EffectGuard.COLOR_LIGHT.isPaused()) return;
        try {
            tickLevel(client);
        } catch (RuntimeException error) {
            failed(error);
        }
    }

    private static void tickLevel(Minecraft client) {
        ClientLevel level = client.level;
        var s = FellesVisualsClient.settings();
        if (!s.coloredLights || level == null) {
            if (trackedLevel == null) return;
            boolean rebake = wasEnabled && trackedLevel == level;
            reset();
            if (rebake && client.player != null) dirtyVisible(client);
            return;
        }
        // Load callbacks can precede this tick. Keep their work when adopting the same level.
        track(level);
        if (client.player == null) return;
        var center = client.player.blockPosition();
        work.cover(center.getX() >> 4, center.getZ() >> 4, client.options.getEffectiveRenderDistance() + 1,
                ColorLightField::scanLoadedColumn);
        if (!wasEnabled || Math.abs(s.coloredLightStrength - lastStrength) > 0.001f) {
            // Strength changes only the vertex tint, never the RGB flood.
            dirtyVisible(client);
            wasEnabled = true;
            lastStrength = s.coloredLightStrength;
        }
        if (!work.priority.isEmpty()) drain(level, work.priority, 6_000_000L);
        if (!work.normal.isEmpty()) drain(level, work.normal, 2_000_000L);
    }

    private static void dirtyVisible(Minecraft client) {
        int d = client.options.getEffectiveRenderDistance();
        SectionPos c = SectionPos.of(client.player.blockPosition());
        client.level.setSectionRangeDirty(c.x() - d, client.level.getMinSectionY(), c.z() - d,
                c.x() + d, client.level.getMaxSectionY(), c.z() + d);
    }

    private static void drain(ClientLevel level, LongLinkedOpenHashSet queue, long budget) {
        long deadline = System.nanoTime() + budget;
        while (!queue.isEmpty() && System.nanoTime() < deadline) {
            long key = queue == work.priority ? work.takePriority() : queue.removeFirstLong();
            int x = SectionPos.x(key), y = SectionPos.y(key), z = SectionPos.z(key);
            if (recompute(level, x, y, z)) level.setSectionDirtyWithNeighbors(x, y, z);
        }
    }

    private static void scanLoadedColumn(int x, int z) {
        if (trackedLevel.hasChunk(x, z)) indexColumn(x, z, trackedLevel.getChunk(x, z));
    }

    /** A chunk arrived or was replaced. Even a dark column can change how neighbouring light spreads. */
    public static void queueChunk(ClientLevel level, int chunkX, int chunkZ) {
        if (EffectGuard.COLOR_LIGHT.isPaused()) return;
        try {
            if (level == null || !FellesVisualsClient.settings().coloredLights
                    || level != Minecraft.getInstance().level || !level.hasChunk(chunkX, chunkZ)) return;
            track(level);
            indexColumn(chunkX, chunkZ, level.getChunk(chunkX, chunkZ));
        } catch (RuntimeException error) {
            failed(error);
        }
    }

    private static void indexColumn(int chunkX, int chunkZ, LevelChunk chunk) {
        BitSet emitters = new BitSet();
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (!section.hasOnlyAir() && section.maybeHas(state -> state.getLightEmission() > 0)) emitters.set(index);
        }
        work.replace(chunkX, chunkZ, emitters);
    }

    public static void unloadChunk(int chunkX, int chunkZ) {
        unloadChunk(trackedLevel, chunkX, chunkZ);
    }

    public static void unloadChunk(ClientLevel level, int chunkX, int chunkZ) {
        if (work == null || trackedLevel != level || EffectGuard.COLOR_LIGHT.isPaused()) return;
        try {
            removeColumn(level, chunkX, chunkZ);
        } catch (RuntimeException error) {
            failed(error);
        }
    }

    private static void removeColumn(ClientLevel level, int chunkX, int chunkZ) {
        work.replace(chunkX, chunkZ, null);
        // Vertex tint samples across column boundaries, even when the neighbour's own field is unchanged.
        for (int sy = work.firstY; sy < work.endY; sy++) {
            if (FIELDS.remove(SectionPos.asLong(chunkX, sy, chunkZ)) != null)
                level.setSectionDirtyWithNeighbors(chunkX, sy, chunkZ);
        }
    }

    /** Mark changed light and occlusion once per section, even during a large fill or explosion. */
    public static void onBlockChanged(ClientLevel level, BlockPos pos, BlockState old, BlockState current) {
        if (EffectGuard.COLOR_LIGHT.isPaused()) return;
        try {
            blockChanged(level, pos, old, current);
        } catch (RuntimeException error) {
            failed(error);
        }
    }

    private static void blockChanged(ClientLevel level, BlockPos pos, BlockState old, BlockState current) {
        if (!FellesVisualsClient.settings().coloredLights || level == null || level != Minecraft.getInstance().level) return;
        if (old.getLightEmission() == current.getLightEmission() && old.getLightDampening() == current.getLightDampening()
                && old.isSolidRender() == current.isSolidRender() && old.getBlock() == current.getBlock()) return;
        track(level);
        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        if (old.getLightEmission() == 0 && current.getLightEmission() == 0 && !work.nearEmitter(sx, sy, sz)) return;
        if (!work.sources.containsKey(SectionPos.asLong(sx, 0, sz))) {
            if (!level.hasChunk(sx, sz)) return;
            indexColumn(sx, sz, level.getChunk(sx, sz));
        }
        work.changed(sx, sy, sz, current.getLightEmission() > 0);
        if (old.getLightEmission() > 0 || current.getLightEmission() > 0)
            work.promoteEmitter(sx, sy, sz);
    }

    /** True when all six neighbours inside this section are the same fluid (an interior lava block). */
    private static boolean buried(LevelChunkSection section, int x, int y, int z, BlockState state) {
        if (x == 0 || y == 0 || z == 0 || x == 15 || y == 15 || z == 15) return false;
        var fluid = state.getFluidState().getType();
        return section.getBlockState(x + 1, y, z).getFluidState().getType() == fluid && section.getBlockState(x - 1, y, z).getFluidState().getType() == fluid
                && section.getBlockState(x, y + 1, z).getFluidState().getType() == fluid && section.getBlockState(x, y - 1, z).getFluidState().getType() == fluid
                && section.getBlockState(x, y, z + 1).getFluidState().getType() == fluid && section.getBlockState(x, y, z - 1).getFluidState().getType() == fluid;
    }

    /** Recomputes one section; returns true when its colours changed (so its mesh must be rebuilt). */
    static boolean recompute(ClientLevel level, int sx, int sy, int sz) {
        long key = SectionPos.asLong(sx, sy, sz);
        if (!level.hasChunk(sx, sz)) return FIELDS.remove(key) != null;
        int ox = (sx << 4) - MARGIN, oy = (sy << 4) - MARGIN, oz = (sz << 4) - MARGIN;
        List<int[]> sources = new ArrayList<>();
        boolean localSource = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Sources: light blocks in the 3x3x3 sections around (those can reach this one).
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                int cx = sx + dx, cz = sz + dz;
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunk(cx, cz);
                // Remember any border source sampled outside the scan, so unloading it invalidates its neighbours.
                if (trackedLevel == level && !work.sources.containsKey(SectionPos.asLong(cx, 0, cz)))
                    indexColumn(cx, cz, chunk);
                for (int dy = -1; dy <= 1; dy++) {
                    int index = level.getSectionIndexFromSectionY(sy + dy);
                    if (index < 0 || index >= chunk.getSectionsCount()) continue;
                    LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir() || !section.maybeHas(state -> state.getLightEmission() > 0)) continue;
                    for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        int emission = state.getLightEmission();
                        if (emission <= 0) continue;
                        if (dx == 0 && dy == 0 && dz == 0) localSource = true;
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
        if (!localSource && trackedLevel == level) work.clearEmitter(sx, sy, sz);
        if (sources.isEmpty()) return FIELDS.remove(key) != null;
        if (scratch == null) scratch = new Scratch();
        byte[][] levels = scratch.levels;
        java.util.Arrays.fill(scratch.dampening, (byte) -1);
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
        byte[] values = scratch.levels[channel];
        IntArrayList[] buckets = scratch.buckets;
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
        byte[] dampening = scratch.dampening;
        byte cached = dampening[i];
        if (cached >= 0) return cached;
        BlockState state = level.getBlockState(pos.set(x, y, z));
        int value = state.getLightEmission() > 0 ? 0 : state.isSolidRender() ? 15 : Math.min(15, state.getLightDampening());
        dampening[i] = (byte) value;
        return value;
    }

    private static int index(int x, int y, int z) { return (y * SIZE + z) * SIZE + x; }
}
