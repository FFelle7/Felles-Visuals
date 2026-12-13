package dev.felle.visuals;

import dev.felle.visuals.pvp.PetalDensity;
import dev.felle.visuals.sky.ArenaReflectionDimensions;

/** Product limits for reflection sharpness and the sparse-to-dense blossom control. */
public final class ArenaRenderSettingsTest {
    public static void main(String[] args) {
        var high = ArenaReflectionDimensions.choose(1600, 900, 16384);
        require(high.width() == 3200 && high.height() == 1800, "High should supersample the camera view at 2x");
        require(high.width() > 1024 * 3 && high.height() > 512 * 3,
            "Reflection should no longer magnify the old 1024x512 spherical atlas");
        var ultra = ArenaReflectionDimensions.choose(1600, 900, 16384, 3);
        require(ultra.width() == 4800 && ultra.height() == 2700, "Ultra should provide 3x samples per axis when memory permits");
        require((long) ultra.width() * ultra.height() * 4 <= 64L * 1024 * 1024, "Ultra texture must remain within 64 MiB");
        var nativePlan = ArenaReflectionDimensions.choose(1600, 900, 16384, 1);
        require(nativePlan.width() == 1600 && nativePlan.height() == 900, "Native should retain native camera detail");
        for (int quality = 1; quality <= 3; quality++) {
            long pixelBudget = ArenaReflectionDimensions.MAX_PIXELS * (quality == 3 ? 2 : 1);
            for (int[] size : new int[][] {{3840,2160}, {7680,4320}, {3440,1440}, {900,1600}, {1600,900}, {1,1}}) {
                for (int limit : new int[] {1024, 4096, 16384}) {
                    var plan = ArenaReflectionDimensions.choose(size[0], size[1], limit, quality);
                    require(plan.width() >= 1 && plan.height() >= 1, "Allocation must have positive dimensions");
                    require(plan.width() <= limit && plan.height() <= limit, "Hardware texture size must be respected");
                    require((long) plan.width() * plan.height() <= pixelBudget, "Reflection pixel budget must be respected");
                    require(plan.scale() > 0 && Float.isFinite(plan.scale()) && plan.scale() <= quality,
                        "Scale must remain finite and bounded by requested quality");
                    double aspectError = Math.abs(plan.width() * (double) size[1] - plan.height() * (double) size[0]);
                    require(aspectError <= size[0] + size[1], "Budget/hardware fallback must preserve camera aspect ratio to pixel rounding");
                }
            }
        }
        var empty = ArenaReflectionDimensions.choose(0, -10, 0, 2);
        require(empty.width() == 1 && empty.height() == 1, "Invalid external dimensions must recover safely");
        require(PetalDensity.count(0) == 0 && PetalDensity.count(-1) == 0, "Zero or negative density should clear petals");
        require(PetalDensity.count(0.5f) == 72, "The existing sparse midpoint should remain 72 petals");
        require(PetalDensity.count(1) == 4096 && PetalDensity.count(1) == PetalDensity.MAX_PETALS,
            "100 percent should allow a dense 4096-petal shower");
        require(PetalDensity.count(1) >= 128 * 20, "Maximum must be dramatically denser than the previous 128-petal cap");
        require(PetalDensity.count(0.9f) > 2000, "The top of the slider should already feel substantially denser");
        int previous = 0;
        for (int step = 0; step <= 1000; step++) {
            int count = PetalDensity.count(step / 1000f);
            require(count >= previous && count <= PetalDensity.MAX_PETALS, "Petal slider must be monotonic and bounded");
            previous = count;
        }
        require(PetalDensity.count(Float.NaN) == 72 && PetalDensity.count(Float.POSITIVE_INFINITY) == 72,
            "Nonfinite density should recover to the sparse default");
        require(PetalDensity.count(10) == 4096, "Density beyond full should clamp to the pool capacity");
        System.out.println("Arena reflection allocation and petal density tests passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
