package dev.felle.visuals.weather;

import java.util.Arrays;
import net.minecraft.world.level.biome.Biome;

/**
 * Render-thread, event-invalidated 64x64 direct-mapped column cache for precipitation type and
 * {@code MOTION_BLOCKING} heightmap queries during weather rendering.
 *
 * <p>Invalidated immediately on every client block change ({@link #invalidateBlock(int, int)}), chunk load/unload
 * ({@link #invalidateChunk(int, int)}), weather-mode change, or level change so terrain edits (e.g. placing a
 * roof block in rain) take effect on the very next frame without relying on time-based expiration.
 */
public final class WeatherColumnCache {
    private static final int SIZE = 4096;
    private static final int MASK = 63;
    private static final Biome.Precipitation[] PRECIP_ENUM = {
        null, Biome.Precipitation.NONE, Biome.Precipitation.RAIN, Biome.Precipitation.SNOW
    };

    private static Object ownerLevel;
    private static int weatherModeOrdinal = -1;
    private static int generation = 1;

    private static final long[] precipKey = new long[SIZE];
    private static final byte[] precipVal = new byte[SIZE];
    private static final int[] precipGen = new int[SIZE];

    private static final long[] heightKey = new long[SIZE];
    private static final int[] heightVal = new int[SIZE];
    private static final int[] heightGen = new int[SIZE];

    private WeatherColumnCache() {}

    public static void ensureContext(Object level, int modeOrdinal) {
        if (ownerLevel != level || weatherModeOrdinal != modeOrdinal) {
            ownerLevel = level;
            weatherModeOrdinal = modeOrdinal;
            invalidateAll();
        }
    }

    /** Don't retain the disconnected level until a later precipitation query. */
    public static void reset() { ensureContext(null, -1); }

    public static void invalidateAll() {
        generation++;
        if (generation == Integer.MAX_VALUE) {
            Arrays.fill(precipGen, 0);
            Arrays.fill(heightGen, 0);
            generation = 1;
        }
    }

    public static void invalidateBlock(int x, int z) {
        int slot = (x & MASK) | ((z & MASK) << 6);
        heightGen[slot] = 0;
        precipGen[slot] = 0;
    }

    public static void invalidateChunk(int chunkX, int chunkZ) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int dz = 0; dz < 16; dz++) {
            int row = ((baseZ + dz) & MASK) << 6;
            for (int dx = 0; dx < 16; dx++) {
                int slot = ((baseX + dx) & MASK) | row;
                heightGen[slot] = 0;
                precipGen[slot] = 0;
            }
        }
    }

    public static Biome.Precipitation getPrecipitation(int x, int y, int z, long packedPos) {
        int slot = (x & MASK) | ((z & MASK) << 6);
        if (precipGen[slot] == generation && precipKey[slot] == packedPos) {
            byte v = precipVal[slot];
            if (v != 0) return PRECIP_ENUM[v];
        }
        return null;
    }

    public static void putPrecipitation(int x, int z, long packedPos, Biome.Precipitation value) {
        if (value == null) return;
        int slot = (x & MASK) | ((z & MASK) << 6);
        byte code = switch (value) {
            case NONE -> (byte) 1;
            case RAIN -> (byte) 2;
            case SNOW -> (byte) 3;
        };
        precipKey[slot] = packedPos;
        precipVal[slot] = code;
        precipGen[slot] = generation;
    }

    public static int getHeightOrMiss(int x, int z) {
        int slot = (x & MASK) | ((z & MASK) << 6);
        long key = (((long) x) << 32) | (z & 0xFFFFFFFFL);
        if (heightGen[slot] == generation && heightKey[slot] == key) {
            return heightVal[slot];
        }
        return Integer.MIN_VALUE;
    }

    public static void putHeight(int x, int z, int height) {
        int slot = (x & MASK) | ((z & MASK) << 6);
        heightKey[slot] = (((long) x) << 32) | (z & 0xFFFFFFFFL);
        heightVal[slot] = height;
        heightGen[slot] = generation;
    }
}
