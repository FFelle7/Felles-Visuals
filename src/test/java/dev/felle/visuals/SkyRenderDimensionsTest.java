package dev.felle.visuals;

import dev.felle.visuals.sky.SkyRenderDimensions;

/** GPU-free regression coverage for bounded supersampling, including oversized/malformed inputs. */
public final class SkyRenderDimensionsTest {
    public static void main(String[] args) {
        check(1920, 1080, 2, 16384, 3840, 2160, 2);
        check(1920, 1080, 4, 16384, 7680, 4320, 4);
        check(2560, 1440, 4, 16384, 10240, 5760, 4);
        // 4K at 4x would require over 500 MiB: retain genuine 2x rather than an arbitrary stretch.
        check(3840, 2160, 4, 16384, 7680, 4320, 2);
        check(3840, 2160, 2, 4096, 3840, 2160, 1);
        check(1920, 1080, 4, 4096, 3840, 2160, 2);
        check(8192, 8192, 4, 32768, 8192, 8192, 1);
        check(1920, 1080, 1, 16384, 1920, 1080, 1);
        check(1920, 1080, -200, 16384, 3840, 2160, 2);
        check(Integer.MAX_VALUE, Integer.MAX_VALUE, 4, Integer.MAX_VALUE,
            Integer.MAX_VALUE, Integer.MAX_VALUE, 1);
        check(1, 1, 4, 16, 4, 4, 4);
        for (int requested : new int[]{1, 2, 4}) {
            var taps = SkyRenderDimensions.nativeSamples(3840, 2160, requested);
            if (taps.width() != 3840 || taps.height() != 2160 || taps.scale() != requested)
                throw new AssertionError("Native framebuffer mismatch " + taps);
        }
        if (SkyRenderDimensions.nativeSamples(1280, 720, -1).scale() != 2)
            throw new AssertionError("Invalid scale fallback");
        for (int[] invalid : new int[][] {{0, 900}, {1600, 0}, {-1, 900}}) {
            try {
                SkyRenderDimensions.nativeSamples(invalid[0], invalid[1], 4);
                throw new AssertionError("Accepted nonpositive native size");
            } catch (IllegalArgumentException expected) {}
            try {
                SkyRenderDimensions.choose(invalid[0], invalid[1], 2, 16384);
                throw new AssertionError("Accepted nonpositive dimensions");
            } catch (IllegalArgumentException expected) {}
        }
        System.out.println("Sky render dimension tests passed");
    }

    private static void check(int width, int height, int requested, int max, int expectedWidth, int expectedHeight, int expectedScale) {
        var plan = SkyRenderDimensions.choose(width, height, requested, max);
        if (plan.width() != expectedWidth || plan.height() != expectedHeight || plan.scale() != expectedScale)
            throw new AssertionError("Unexpected sky plan: " + plan);
    }
}
