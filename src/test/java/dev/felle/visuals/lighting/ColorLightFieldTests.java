package dev.felle.visuals.lighting;

import dev.felle.visuals.EffectGuard;
import java.util.BitSet;
import net.minecraft.core.SectionPos;

/** Column events and scheduling, without a running client or world. */
public final class ColorLightFieldTests {
    private static final int LOW = -4, COUNT = 24, HIGH = LOW + COUNT - 1;

    public static void main(String[] args) throws Exception {
        priorityAndHeightBounds();
        unloadBeforeCacheEviction();
        darkNeighbourAndReplacement();
        changedLampAndMissingTargets();
        lampUnderLoad();
        denseNeighbourCoalescing();
        movingCoverage();
        failedHookAndTick();
        System.out.println("Color light field tests passed");
    }

    private static void priorityAndHeightBounds() {
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> true);
        work.replace(-5, 6, emitters(LOW, HIGH));
        check(work.normal.size() == 9 * 4, "Both world edges clip to two valid target heights");
        for (int i = 0; i < 10; i++) work.changed(-5, LOW, 6, true);
        check(work.priority.size() == 9 * 2 && work.normal.size() == 9 * 2, "Promotion is unique");
        work.replace(-5, 6, emitters(LOW, HIGH));
        check(work.priority.size() == 9 * 2 && work.normal.size() == 9 * 2, "Arrival cannot demote priority");
        for (long key : work.priority) check(!work.normal.contains(key), "Duplicate queued target");
        check(work.priority.contains(SectionPos.asLong(-6, LOW + 1, 5)), "Negative diagonal neighbour missing");
    }

    private static void unloadBeforeCacheEviction() {
        // The chunk unload callback can fire while hasChunk still returns true.
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> true);
        work.replace(0, 0, emitters(0, 7));
        work.changed(0, 0, 0, true);
        work.replace(0, 0, null);
        check(work.sources.isEmpty(), "Unloaded light retained");
        check(work.priority.size() == 8 * 3 && work.normal.size() == 8 * 3, "Neighbour work was lost");
        for (int y = LOW; y <= HIGH; y++) {
            long key = SectionPos.asLong(0, y, 0);
            check(!work.normal.contains(key) && !work.priority.contains(key), "Unloaded work survived");
        }
        work.replace(0, 0, emitters(3));
        work.normal.clear();
        work.priority.clear();
        work.replace(0, 0, null);
        check(work.normal.size() == 8 * 3, "Previously baked neighbours must lose the source");
    }

    private static void darkNeighbourAndReplacement() {
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> true);
        work.replace(1, -1, emitters(4));
        work.normal.clear();
        work.replace(0, 0, emitters());
        check(work.normal.size() == 4 * 3, "Only common neighbours can see a diagonal change");
        check(work.normal.contains(SectionPos.asLong(0, 4, 0)), "New dark wall must sample existing light");
        check(work.normal.contains(SectionPos.asLong(1, 5, 0)), "Missing neighbouring occlusion update");
        work.normal.clear();
        work.replace(0, 0, null);
        check(work.normal.size() == 3 * 3, "Removing a dark wall must refresh its neighbours");
        work.normal.clear();
        work.replace(1, -1, emitters(10));
        check(work.normal.size() == 9 * 6, "Replacing a column must update both old and new lights");
        check(!work.nearEmitter(1, 4, -1) && work.nearEmitter(1, 10, -1), "Source index is stale");
    }

    private static void changedLampAndMissingTargets() {
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> x == 0 && z == 0);
        work.replace(0, 0, emitters());
        work.changed(0, 5, 0, true);
        check(work.priority.size() == 3, "An absent target was queued");
        check(work.nearEmitter(-1, 4, 1) && !work.nearEmitter(-1, 3, 1), "Lamp reach is incorrect");
        work.clearEmitter(0, 5, 0);
        check(!work.nearEmitter(0, 5, 0), "A spent lamp must stop causing occlusion work");
        work.changed(0, 5, 0, true);
        work.priority.clear();
        work.replace(0, 0, null);
        check(work.normal.isEmpty() && !work.nearEmitter(0, 5, 0), "Last light retained after unload");
    }

    private static void lampUnderLoad() {
        var work = new ColorLightField.Work(LOW, COUNT, (x,z) -> x < 20);
        for (int i = 0; i < 12; i++) work.changed(i, 2, i, false);
        long oldest = work.priority.firstLong();
        long lamp = SectionPos.asLong(-1, 7, 0);
        work.changed(-1, 7, 0, true);
        work.promoteEmitter(-1, 7, 0);
        work.changed(-1, 7, 0, false);
        work.promoteEmitter(-1, 7, 0);
        check(work.emittersChanged.size() == 1 && work.takePriority() == lamp, "Stale lamp under wall backlog");
        check(!work.priority.contains(lamp) && !work.normal.contains(lamp), "Source flood would run twice");
        work.changed(-1, 7, 0, true);
        work.promoteEmitter(-1, 7, 0);
        check(work.takePriority() == oldest, "Repeated lamp updates starved an older wall edit");
        check(work.takePriority() == lamp, "Lamp restore was lost");
        work.changed(-1, 7, 0, true);
        work.promoteEmitter(-1, 7, 0);
        work.replace(-1, 0, null);
        work.changed(20, 7, 0, true);
        work.promoteEmitter(20, 7, 0);
        check(work.emittersChanged.isEmpty(), "Missing or unloaded lamp stayed scheduled");
        while (!work.priority.isEmpty()) work.takePriority();
        check(work.emittersChanged.isEmpty(), "Stale urgent source after draining");
    }

    private static void denseNeighbourCoalescing() {
        int[] queries = {0};
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> {
            queries[0]++;
            return true;
        });
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
            work.replace(x, z, emitters(5, 6, 7));
        work.normal.clear();
        queries[0] = 0;
        work.replace(0, 0, emitters(5, 6, 7));
        check(queries[0] == 9, "Dense neighbours must share one availability check per target");
        check(work.normal.size() == 9 * 5, "Merged height range lost its margins");
    }

    private static void movingCoverage() {
        var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> true);
        work.replace(0, 0, emitters());
        var visited = new java.util.HashSet<Long>();
        ColorLightField.Scan scan = (x, z) ->
            check(visited.add(SectionPos.asLong(x, 0, z)), "Column scanned twice");
        work.cover(0, 0, 2, scan);
        check(visited.size() == 24 && !visited.contains(0L), "Arrival before first scan was repeated");
        visited.clear();
        work.cover(0, 0, 2, scan);
        check(visited.isEmpty(), "Stationary view repeated a scan");
        work.cover(1, -1, 2, scan);
        check(visited.size() == 9 && visited.contains(SectionPos.asLong(3, 0, -3)),
                "Diagonal movement must include the newly visible corner exactly once");
        visited.clear();
        work.cover(1, -1, 1, scan);
        check(visited.isEmpty(), "Shrinking view scheduled new work");
        work.cover(1, -1, 2, scan);
        check(visited.size() == 16, "Changing distance missed resident columns");
        visited.clear();
        work.cover(-9, -9, 2, scan);
        check(visited.size() == 25, "Teleport did not rescan all newly visible columns");
    }

    @SuppressWarnings("unchecked")
    private static void failedHookAndTick() throws Exception {
        var pending = ColorLightField.class.getDeclaredField("work");
        var fields = ColorLightField.class.getDeclaredField("FIELDS");
        var retry = EffectGuard.class.getDeclaredMethod("retry");
        pending.setAccessible(true);
        fields.setAccessible(true);
        retry.setAccessible(true);
        var cached = (java.util.Map<Long, short[]>) fields.get(null);
        var log = java.util.logging.Logger.getLogger("FellesVisuals");
        var level = log.getLevel();
        try {
            log.setLevel(java.util.logging.Level.OFF);
            var work = new ColorLightField.Work(LOW, COUNT, (x, z) -> { throw new IllegalStateException("unload"); });
            work.sources.put(0, emitters(0));
            pending.set(null, work);
            cached.put(0L, new short[4096]);
            ColorLightField.unloadChunk(0, 0);
            check(EffectGuard.COLOR_LIGHT.isPaused() && pending.get(null) == null && cached.isEmpty(),
                    "A failed chunk hook left work or mesh fields behind");
            retry.invoke(null);
            check(!EffectGuard.COLOR_LIGHT.isPaused(), "Lighting did not resume");
            pending.set(null, work);
            cached.put(0L, new short[4096]);
            ColorLightField.tick(null); // Fail on the client access before any Fabric or world lookup.
            check(EffectGuard.COLOR_LIGHT.isPaused() && pending.get(null) == null && cached.isEmpty(),
                    "A failed tick left work or mesh fields behind");
        } finally {
            ColorLightField.reset();
            retry.invoke(null);
            log.setLevel(level);
        }
    }

    private static BitSet emitters(int... heights) {
        BitSet bits = new BitSet();
        for (int y : heights) bits.set(y - LOW);
        return bits;
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
