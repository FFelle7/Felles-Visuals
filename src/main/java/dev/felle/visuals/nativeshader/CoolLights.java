package dev.felle.visuals.nativeshader;

import dev.felle.visuals.lighting.LightPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Finds the nearest soul fires, sculk and other blue lights a few hundred blocks at a time. Vanilla's light map only
 * knows one block light colour, so these are the lights whose surroundings need their own tint.
 */
final class CoolLights {
    private static final int REACH = 10, SIDE = 2 * REACH + 1, TOTAL = SIDE * SIDE * SIDE, PER_TICK = 512;
    static final int COUNT = NativeShaderFrame.COOL_COUNT;

    final double[] x = new double[COUNT], y = new double[COUNT], z = new double[COUNT];
    final float[] reach = new float[COUNT], weight = new float[COUNT];
    final int[] color = new int[COUNT];
    int count;

    private final int[] foundX = new int[COUNT], foundY = new int[COUNT], foundZ = new int[COUNT], foundColor = new int[COUNT], foundStrength = new int[COUNT];
    private final int[] foundDistance = new int[COUNT];
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private int found, next, originX, originY, originZ;

    void tick(Level level, BlockPos camera) {
        if (next == 0) {
            found = 0;
            originX = camera.getX(); originY = camera.getY(); originZ = camera.getZ();
        }
        int end = Math.min(TOTAL, next + PER_TICK);
        for (; next < end; next++) {
            int dx = next % SIDE - REACH, dz = next / SIDE % SIDE - REACH, dy = next / (SIDE * SIDE) - REACH;
            at.set(originX + dx, originY + dy, originZ + dz);
            var state = level.getBlockState(at);
            if (state.isAir()) continue;
            int strength = LightPalette.strength(state);
            if (strength <= 0) continue;
            int rgb = LightPalette.color(state, level, at);
            if (!cool(rgb)) continue;
            insert(at.getX(), at.getY(), at.getZ(), rgb, strength, dx * dx + dy * dy + dz * dz);
        }
        if (next >= TOTAL) {
            next = 0;
            publish();
        }
        for (int i = 0; i < count; i++) weight[i] = Math.min(1f, weight[i] + 0.1f);
    }

    static boolean cool(int rgb) { return (rgb & 255) > (rgb >> 16 & 255) + 24; }

    /** Keeps the four nearest, in order. */
    private void insert(int px, int py, int pz, int rgb, int strength, int distance) {
        int slot = found;
        while (slot > 0 && foundDistance[slot - 1] > distance) slot--;
        if (slot >= COUNT) return;
        for (int i = Math.min(found, COUNT - 1); i > slot; i--) {
            foundX[i] = foundX[i - 1]; foundY[i] = foundY[i - 1]; foundZ[i] = foundZ[i - 1];
            foundColor[i] = foundColor[i - 1]; foundStrength[i] = foundStrength[i - 1]; foundDistance[i] = foundDistance[i - 1];
        }
        foundX[slot] = px; foundY[slot] = py; foundZ[slot] = pz;
        foundColor[slot] = rgb; foundStrength[slot] = strength; foundDistance[slot] = distance;
        if (found < COUNT) found++;
    }

    /** A light that was already shown keeps its weight, so finishing a scan never makes one blink. */
    private void publish() {
        for (int i = 0; i < found; i++) {
            float kept = 0f;
            for (int j = 0; j < count; j++)
                if (x[j] == foundX[i] + 0.5 && y[j] == foundY[i] + 0.5 && z[j] == foundZ[i] + 0.5) kept = weight[j];
            // Park the weight in the reach array until every old one has been read.
            reach[i] = kept;
        }
        for (int i = 0; i < found; i++) {
            x[i] = foundX[i] + 0.5; y[i] = foundY[i] + 0.5; z[i] = foundZ[i] + 0.5;
            color[i] = foundColor[i];
            weight[i] = reach[i];
            reach[i] = 3f + 0.45f * foundStrength[i];
        }
        count = found;
    }

    void clear() { count = found = next = 0; }
}
