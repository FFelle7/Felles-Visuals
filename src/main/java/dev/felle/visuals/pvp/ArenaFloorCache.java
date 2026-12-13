package dev.felle.visuals.pvp;

import dev.felle.visuals.world.WorldLight;
import dev.felle.visuals.world.WorldMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Loaded chunk coverage, independent of the player's altitude or proximity to a floor.
 * Scans are incremental and publish complete chunk snapshots; old snapshots stay visible during refresh.
 */
final class ArenaFloorCache {
    private static final int CANDIDATE_SECTIONS_PER_TICK = 16;
    private static final int SECTION_CHECKS_PER_TICK = 256;
    // Block edits are event-driven. Periodic refresh picks up lighting changes.
    private static final int REFRESH_TICKS = 600;
    private static final int NEAR_REFRESH_TICKS = 80;
    private final Map<Long, ChunkFloor> chunks = new HashMap<>();
    private ClientLevel level;
    private java.util.Set<Block> blocks;
    private boolean allBlocks;
    private int selectionVersion, discoverTicks, urgentStreak;
    private long ticks;
    private Scanner scanner;

    ArenaFloorCache() {
        ClientChunkEvents.CHUNK_LOAD.register(this::loaded);
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            if (world == level && chunks.remove(chunk.getPos().pack()) != null) dirtyNeighbors(chunk.getPos());
        });
    }

    void reset() {
        chunks.clear(); scanner = null; level = null; blocks = null;
        discoverTicks = 0; urgentStreak = 0; ticks = 0;
    }

    /** Keep the event-backed loaded-chunk index while disabled, but discard visual snapshots once. */
    void deactivate(ClientLevel world) {
        if (world != level) { reset(); level = world; return; }
        if (blocks != null || scanner != null) {
            scanner = null; blocks = null;
            for (ChunkFloor floor : chunks.values()) floor.clear();
        }
    }

    private void loaded(ClientLevel world, LevelChunk chunk) {
        // ClientLevel.hasChunk() is deliberately always true, and getChunk() can return the shared
        // EmptyLevelChunk at (0,0). Never let that placeholder replace the actual origin snapshot.
        if (chunk instanceof EmptyLevelChunk) return;
        if (level != world) { reset(); level = world; }
        long key = chunk.getPos().pack();
        ChunkFloor old = chunks.get(key);
        if (old == null || old.chunk != chunk) {
            chunks.put(key, new ChunkFloor(chunk));
            dirtyNeighbors(chunk.getPos());
        }
    }

    private void dirtyNeighbors(ChunkPos pos) {
        if (blocks == null) return;
        for (Direction face : SIDE_FACES) markDirty(chunkAt(pos.x() + face.getStepX(), pos.z() + face.getStepZ()));
    }

    void tick(Minecraft client, java.util.Set<Block> selected, boolean everyBlock) {
        ClientLevel world = client.level;
        if (world != level) { reset(); level = world; }
        if (!java.util.Objects.equals(blocks, selected) || allBlocks != everyBlock) {
            boolean canKeep = everyBlock && blocks != null;
            blocks = java.util.Set.copyOf(selected); allBlocks = everyBlock; selectionVersion++;
            scanner = null;
            if (!canKeep) for (ChunkFloor floor : chunks.values()) floor.clear();
            discoverTicks = 0;
        }
        ticks++;
        int centerX = client.player.blockPosition().getX() >> 4;
        int centerZ = client.player.blockPosition().getZ() >> 4;
        // Events cover every loaded chunk. This discovery also handles enabling the module mid-world.
        if (discoverTicks-- <= 0) {
            discoverTicks = 199;
            int radius = client.options.getEffectiveRenderDistance() + 3;
            var source = world.getChunkSource();
            for (int x = centerX - radius; x <= centerX + radius; x++)
                for (int z = centerZ - radius; z <= centerZ + radius; z++) {
                    // Unlike ClientLevel.getChunk(), this nullable lookup never supplies the (0,0) dummy.
                    LevelChunk loaded = source.getChunkNow(x, z);
                    if (loaded != null && loaded.getPos().x() == x && loaded.getPos().z() == z) loaded(world, loaded);
                }
            chunks.entrySet().removeIf(entry -> {
                var pos = entry.getValue().chunk.getPos();
                return source.getChunkNow(pos.x(), pos.z()) != entry.getValue().chunk;
            });
        }
        int checked = 0, candidates = 0;
        long deadline = System.nanoTime() + 1_500_000L;
        do {
            if (scanner == null || chunks.get(scanner.floor.chunk.getPos().pack()) != scanner.floor) {
                ChunkFloor next = nextChunk(centerX, centerZ);
                if (next == null) { scanner = null; break; }
                scanner = new Scanner(next);
            }
            if (scanner.section >= scanner.floor.chunk.getSectionsCount()) {
                scanner.publish(); scanner = null; continue;
            }
            LevelChunkSection section = scanner.floor.chunk.getSection(scanner.section);
            checked++;
            if (scanner.layer != 0 || !section.hasOnlyAir() && section.maybeHas(state -> allBlocks ? !state.isAir() : blocks.contains(state.getBlock()))) {
                scanner.scanLayer(section);
                if (++scanner.layer < 16) continue;
                scanner.layer = 0;
                candidates++;
            }
            scanner.section++;
        } while (checked < SECTION_CHECKS_PER_TICK && candidates < CANDIDATE_SECTIONS_PER_TICK && System.nanoTime() < deadline);
        if (scanner != null && scanner.section >= scanner.floor.chunk.getSectionsCount()) {
            scanner.publish(); scanner = null;
        }
    }

    private ChunkFloor nextChunk(int centerX, int centerZ) {
        ChunkFloor urgent = null, background = null;
        int backgroundPriority = Integer.MAX_VALUE;
        long urgentDistance = Long.MAX_VALUE, backgroundTime = Long.MAX_VALUE, backgroundDistance = Long.MAX_VALUE;
        for (ChunkFloor floor : chunks.values()) {
            boolean fresh = floor.version != selectionVersion;
            long dx = floor.chunk.getPos().x() - centerX, dz = floor.chunk.getPos().z() - centerZ;
            long distance = dx * dx + dz * dz;
            boolean nearby = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
            boolean nearRefresh = nearby && ticks - floor.scannedAt >= NEAR_REFRESH_TICKS;
            if (!fresh && !nearRefresh && ticks - floor.scannedAt < REFRESH_TICKS) continue;
            if (nearby && (fresh || nearRefresh)) {
                if (distance < urgentDistance || (distance == urgentDistance && (urgent == null || floor.scannedAt < urgent.scannedAt))) {
                    urgent = floor; urgentDistance = distance;
                }
                continue;
            }
            // Fresh/dirty far chunks precede routine refreshes; oldest-first refresh prevents starvation.
            int priority = fresh ? 1 : 2;
            long time = floor.scannedAt;
            if (priority < backgroundPriority || (priority == backgroundPriority &&
                    (time < backgroundTime || (time == backgroundTime && distance < backgroundDistance)))) {
                background = floor; backgroundPriority = priority; backgroundTime = time; backgroundDistance = distance;
            }
        }
        // A nearby update must not wait behind a large initial terrain scan, but nearby refreshes must
        // not monopolise a tall world's scan budget either. Reserve every third job for other chunks.
        if (urgent != null && (urgentStreak < 2 || background == null)) { urgentStreak++; return urgent; }
        if (background != null) { urgentStreak = 0; return background; }
        return null;
    }

    /** Invalidate once by chunk, not one queued job per block in a bulk network update. */
    void markDirty(BlockPos pos) {
        if (blocks == null) return;
        int x = pos.getX(), z = pos.getZ();
        markDirty(chunkAt(x >> 4, z >> 4));
        if ((x & 15) == 0) markDirty(chunkAt((x >> 4) - 1, z >> 4));
        if ((x & 15) == 15) markDirty(chunkAt((x >> 4) + 1, z >> 4));
        if ((z & 15) == 0) markDirty(chunkAt(x >> 4, (z >> 4) - 1));
        if ((z & 15) == 15) markDirty(chunkAt(x >> 4, (z >> 4) + 1));
    }

    private void markDirty(ChunkFloor floor) {
        if (floor == null) return;
        floor.revision++;
        floor.version = -1;
        // If a scan is already in flight, keep its bounded progress. Its revision check at publish
        // schedules another pass when an update arrived after an earlier section was visited.
    }

    boolean hasFloor() {
        for (ChunkFloor floor : chunks.values()) if (floor.cells.length != 0 || floor.sides.length != 0) return true;
        return false;
    }

    boolean isFloor(BlockPos pos) {
        ChunkFloor floor = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
        return floor != null && Arrays.binarySearch(floor.cells, pos.asLong()) >= 0;
    }

    int scannedChunkCount() {
        int count = 0;
        for (ChunkFloor floor : chunks.values()) if (floor.version == selectionVersion) count++;
        return count;
    }

    int loadedChunkCount() { return chunks.size(); }
    int cachedFloorCount() {
        int count = 0;
        for (ChunkFloor floor : chunks.values()) count += floor.cells.length;
        return count;
    }
    Collection<ChunkFloor> floors() { return chunks.values(); }
    ChunkFloor chunkAt(int x, int z) { return chunks.get(ChunkPos.pack(x, z)); }

    static final class ChunkFloor {
        final LevelChunk chunk;
        long[] cells = new long[0];
        Strip[] strips = new Strip[0];
        Patch[] patches = new Patch[0];
        /** Exposed north, south, east and west faces of the selected blocks; drawn, never walked on. */
        Side[] sides = new Side[0];
        WorldMesh mesh, reflectionMesh;
        AABB bounds;
        int meshCapacity, reflectionCapacity;
        int version = -1;
        long revision;
        long scannedAt;
        ChunkFloor(LevelChunk chunk) { this.chunk = chunk; }
        void clear() { cells = new long[0]; strips = new Strip[0]; patches = new Patch[0]; sides = new Side[0]; mesh = null; reflectionMesh = null; bounds = null; version = -1; }
    }

    record Strip(int x0, int x1, int y, int z, int light0, int light1) {}

    /** Adjacent rows with identical ends and lighting form one material quad. Mist still uses its row edge fades. */
    record Patch(Strip first, int lastZ) {}

    static Patch[] mergeRows(Strip[] strips) {
        var patches = new ArrayList<Patch>();
        int[] previous = new int[16];
        Arrays.fill(previous, -1);
        for (Strip row : strips) {
            int column = row.x0() & 15;
            int index = previous[column];
            if (index >= 0) {
                Patch patch = patches.get(index);
                Strip first = patch.first();
                if (patch.lastZ() + 1 == row.z() && first.y() == row.y() && first.x1() == row.x1()
                    && first.light0() == row.light0() && first.light1() == row.light1()) {
                    patches.set(index, new Patch(first, row.z()));
                    continue;
                }
            }
            previous[column] = patches.size();
            patches.add(new Patch(row, row.z()));
        }
        return patches.toArray(Patch[]::new);
    }

    /**
     * A run of exposed side faces, one block high. {@code face} is the outward direction; the run starts at
     * block (x, y, z) and continues {@code length} blocks along +x (north/south faces) or +z (east/west faces).
     * Light is sampled in the open block the face looks into, at each end.
     */
    record Side(Direction face, int x, int y, int z, int length, int light0, int light1) {}

    static final Direction[] SIDE_FACES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** Water is transparent: keep the selected material on its bed and banks, just as when dry. */
    static boolean openForMaterial(BlockState neighbor, BlockGetter world, BlockPos pos, boolean above) {
        return !neighbor.isSolidRender()
                && (!above || neighbor.getCollisionShape(world, pos).isEmpty())
                && (neighbor.getFluidState().isEmpty() || neighbor.getFluidState().is(FluidTags.WATER));
    }

    private final class Scanner {
        final ChunkFloor floor;
        final ArrayList<Strip> strips = new ArrayList<>();
        final ArrayList<Side> sides = new ArrayList<>();
        final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        long[] cells = new long[256];
        int count, section, layer;
        final long revision;
        Scanner(ChunkFloor floor) { this.floor = floor; this.revision = floor.revision; }

        // One byte per block in the current horizontal slice. Selection, shape and exposed faces
        // are shared by the top and four side strip builders.
        final byte[] faces = new byte[256];
        static final int TOP = 16;

        void scanLayer(LevelChunkSection states) {
            int bx = floor.chunk.getPos().x() << 4, bz = floor.chunk.getPos().z() << 4;
            int by = level.getMinY() + (section << 4) + layer;
            boolean hasSides = false;
            for (int z = 0; z < 16; z++) {
                int start = -1;
                for (int x = 0; x <= 16; x++) {
                    int mask = 0;
                    if (x < 16) {
                        mask = exposedFaces(states, x, z, bx, by, bz);
                        faces[z * 16 + x] = (byte)mask;
                        hasSides |= (mask & (TOP - 1)) != 0;
                    }
                    if ((mask & TOP) != 0) {
                        if (start < 0) start = x;
                        if (count == cells.length) cells = Arrays.copyOf(cells, cells.length * 2);
                        cells[count++] = BlockPos.asLong(bx + x, by, bz + z);
                    } else if (start >= 0) {
                        int light0 = WorldLight.byteAt(level, probe.set(bx + start, by + 1, bz + z));
                        int light1 = WorldLight.byteAt(level, probe.set(bx + x - 1, by + 1, bz + z));
                        strips.add(new Strip(bx + start, bx + x - 1, by, bz + z, light0, light1));
                        start = -1;
                    }
                }
            }
            if (hasSides) for (int i = 0; i < SIDE_FACES.length; i++) scanSides(SIDE_FACES[i], 1 << i, bx, by, bz);
        }

        private int exposedFaces(LevelChunkSection states, int x, int z, int bx, int by, int bz) {
            BlockState state = states.getBlockState(x, layer, z);
            if (allBlocks ? state.isAir() : !blocks.contains(state.getBlock())) return 0;
            probe.set(bx + x, by + 1, bz + z);
            var above = layer < 15 ? states.getBlockState(x, layer + 1, z) : level.getBlockState(probe);
            int mask = openForMaterial(above, level, probe, true) ? TOP : 0;
            for (int i = 0; i < SIDE_FACES.length; i++) {
                Direction face = SIDE_FACES[i];
                int nx = x + face.getStepX(), nz = z + face.getStepZ();
                probe.set(bx + nx, by, bz + nz);
                var next = ((nx | nz) & ~15) == 0 ? states.getBlockState(nx, layer, nz) : level.getBlockState(probe);
                if (openForMaterial(next, level, probe, false)) mask |= 1 << i;
            }
            if (mask == 0) return 0;
            var shape = state.getCollisionShape(level, probe.set(bx + x, by, bz + z));
            if ((mask & TOP) != 0 && !Block.isFaceFull(shape, Direction.UP)) mask &= ~TOP;
            for (int i = 0; i < SIDE_FACES.length; i++) {
                if ((mask & (1 << i)) != 0 && !Block.isFaceFull(shape, SIDE_FACES[i])) mask &= ~(1 << i);
            }
            return mask;
        }

        private void scanSides(Direction face, int bit, int bx, int by, int bz) {
            boolean alongX = face.getAxis() == Direction.Axis.Z;
            for (int across = 0; across < 16; across++) {
                int start = -1;
                for (int along = 0; along <= 16; along++) {
                    int index = alongX ? across * 16 + along : along * 16 + across;
                    if (along < 16 && (faces[index] & bit) != 0) {
                        if (start < 0) start = along;
                        continue;
                    }
                    if (start < 0) continue;
                    int sx = bx + (alongX ? start : across), sz = bz + (alongX ? across : start);
                    int ex = bx + (alongX ? along - 1 : across), ez = bz + (alongX ? across : along - 1);
                    int light0 = WorldLight.byteAt(level, probe.set(sx + face.getStepX(), by, sz + face.getStepZ()));
                    int light1 = WorldLight.byteAt(level, probe.set(ex + face.getStepX(), by, ez + face.getStepZ()));
                    sides.add(new Side(face, sx, by, sz, along - start, light0, light1));
                    start = -1;
                }
            }
        }

        void publish() {
            Arrays.sort(cells, 0, count);
            floor.cells = Arrays.copyOf(cells, count);
            floor.strips = strips.toArray(Strip[]::new);
            floor.patches = mergeRows(floor.strips);
            floor.sides = sides.toArray(Side[]::new);
            if (floor.strips.length > 0 || floor.sides.length > 0) {
                double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
                for (Strip strip : floor.strips) { minY = Math.min(minY, strip.y() + 0.99); maxY = Math.max(maxY, strip.y() + 1.85); }
                for (Side side : floor.sides) { minY = Math.min(minY, side.y() - 0.01); maxY = Math.max(maxY, side.y() + 1.01); }
                int bx = floor.chunk.getPos().x() << 4, bz = floor.chunk.getPos().z() << 4;
                floor.bounds = new AABB(bx - 0.01, minY, bz - 0.01, bx + 16.01, maxY, bz + 16.01);
            } else floor.bounds = null;
            // Allocate for this snapshot, not a global radius/cell/quad cap. No selected faces are dropped.
            int quads = floor.patches.length + floor.sides.length;
            if (quads > 0 && (floor.mesh == null || quads > floor.meshCapacity)) {
                floor.mesh = new WorldMesh(quads, false);
                floor.meshCapacity = quads;
            }
            if (quads > 0 && (floor.reflectionMesh == null || floor.patches.length > floor.reflectionCapacity)) {
                floor.reflectionCapacity = floor.patches.length;
                floor.reflectionMesh = new WorldMesh(floor.reflectionCapacity, false);
            }
            floor.version = revision == floor.revision ? selectionVersion : -1;
            floor.scannedAt = ticks;
        }
    }
}
