package dev.felle.visuals.sky;

/** Screen-matched reflection allocation: up to four samples per output pixel, bounded to 32 MiB. */
public final class ArenaReflectionDimensions {
    public static final long MAX_PIXELS = 8_388_608L;
    public record Plan(int width, int height, float scale) {}
    private ArenaReflectionDimensions() {}

    public static Plan choose(int outputWidth, int outputHeight, int maxTextureSize) {
        return choose(outputWidth, outputHeight, maxTextureSize, 2);
    }
    public static Plan choose(int outputWidth, int outputHeight, int maxTextureSize, int quality) {
        int requested = Math.clamp(quality, 1, 3);
        long budget = requested == 3 ? MAX_PIXELS * 2 : MAX_PIXELS;
        int width = Math.max(1, outputWidth), height = Math.max(1, outputHeight);
        int limit = Math.max(1, maxTextureSize);
        double scale = Math.min(requested, Math.sqrt(budget / ((double) width * height)));
        scale = Math.min(scale, Math.min(limit / (double) width, limit / (double) height));
        int reflectedWidth = Math.max(1, (int) Math.floor(width * scale));
        int reflectedHeight = Math.max(1, (int) Math.floor(height * scale));
        return new Plan(reflectedWidth, reflectedHeight, (float) scale);
    }
}
