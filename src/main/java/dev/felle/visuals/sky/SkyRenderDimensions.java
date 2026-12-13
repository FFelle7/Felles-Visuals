package dev.felle.visuals.sky;

/** Pure sizing policy: supersample only the sky, with an explicit 256 MiB RGBA8 ceiling. */
public final class SkyRenderDimensions {
    public static final long MAX_SUPERSAMPLED_PIXELS = 64L * 1024L * 1024L;

    private SkyRenderDimensions() {}

    /** Native shader taps use the display attachment. No larger texture is allocated. */
    public static Plan nativeSamples(int width, int height, int requestedScale) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Sky dimensions must be positive");
        int scale = requestedScale == 4 ? 4 : requestedScale == 1 ? 1 : 2;
        return new Plan(width, height, scale);
    }

    /** Retain the allocation limit for callers which actually need a scaled texture. */
    public static Plan choose(int width, int height, int requestedScale, int maxTextureSize) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Sky dimensions must be positive");
        int scale = requestedScale == 4 ? 4 : requestedScale == 1 ? 1 : 2;
        while (scale > 1) {
            long scaledWidth = (long) width * scale;
            long scaledHeight = (long) height * scale;
            if (scaledWidth <= maxTextureSize && scaledHeight <= maxTextureSize
                && scaledWidth * scaledHeight <= MAX_SUPERSAMPLED_PIXELS) {
                return new Plan((int) scaledWidth, (int) scaledHeight, scale);
            }
            scale /= 2;
        }
        // Native dimensions are already owned and validated by Minecraft; no extra texture is allocated.
        return new Plan(width, height, 1);
    }

    public record Plan(int width, int height, int scale) {}
}
