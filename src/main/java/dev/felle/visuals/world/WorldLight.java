package dev.felle.visuals.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Approximate on-screen brightness of a block position (0..255), for effects drawn without the lightmap. */
public final class WorldLight {
    private WorldLight() {}

    public static float at(Level level, BlockPos pos) {
        int raw = level.getRawBrightness(pos, level.getSkyDarken());
        float t = raw / 15f;
        return 0.08f + 0.92f * t * t * (1.6f - 0.6f * t);
    }

    public static int byteAt(Level level, BlockPos pos) { return Math.round(Math.min(1f, at(level, pos)) * 255); }
}
