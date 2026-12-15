package dev.felle.visuals.audio;

/**
 * 8-band equalizer maths for two chained OpenAL Soft EFX equalizer stages (low shelf, two peaking bands,
 * high shelf per stage). Pure math, tested without Minecraft or OpenAL.
 */
public final class SoundEqMath {
    private SoundEqMath() {}

    public enum Kind { LOW_SHELF, PEAK, HIGH_SHELF }

    public record Band(String name, String shortName, int stage, int param, Kind kind, float defaultFreq, float minFreq, float maxFreq) {}

    public static final Band[] BANDS = {
        new Band("Sub-bass (60 Hz)", "SUB", 0, 0, Kind.LOW_SHELF, 60f, 50f, 800f),
        new Band("Bass (150 Hz)", "BASS", 1, 0, Kind.LOW_SHELF, 150f, 50f, 800f),
        new Band("Low-mid (400 Hz)", "LOW", 0, 1, Kind.PEAK, 400f, 200f, 3000f),
        new Band("Mid (1 kHz)", "MID", 1, 1, Kind.PEAK, 1000f, 200f, 3000f),
        new Band("Upper-mid (2.5 kHz)", "UPR", 0, 2, Kind.PEAK, 2500f, 1000f, 8000f),
        new Band("Presence (5 kHz)", "PRES", 1, 2, Kind.PEAK, 5000f, 1000f, 8000f),
        new Band("Treble (6 kHz)", "TREB", 0, 3, Kind.HIGH_SHELF, 6000f, 4000f, 16000f),
        new Band("Air (12 kHz)", "AIR", 1, 3, Kind.HIGH_SHELF, 12000f, 4000f, 16000f),
    };
    public static final int BAND_COUNT = BANDS.length;
    public static final float MIN_DB = -18f;
    public static final float MAX_DB = 18f;
    public static final float DEFAULT_WIDTH = 1.0f;
    public static final float FLAT_EPSILON_DB = 0.05f;

    public static float clampDb(float db) {
        if (Float.isNaN(db) || Float.isInfinite(db)) return 0f;
        return Math.max(MIN_DB, Math.min(MAX_DB, db));
    }

    public static float dbToLinear(float db) {
        return (float) Math.pow(10.0, db / 20.0);
    }

    /** Per-band gain sent to OpenAL EFX: band slider plus Bass/Treble macros, clamped to +-18 dB per stage. */
    public static float[] effectiveGains(SoundEqConfig config) {
        float[] g = new float[BAND_COUNT];
        if (config.gains != null) {
            for (int i = 0; i < Math.min(BAND_COUNT, config.gains.length); i++) g[i] = config.gains[i];
        }
        float bass = config.bassBoost;
        float treble = config.trebleBoost;
        g[0] += 0.75f * bass;
        g[1] += 0.50f * bass;
        g[5] += 0.30f * treble;
        g[6] += 0.60f * treble;
        g[7] += 0.60f * treble;
        for (int i = 0; i < BAND_COUNT; i++) g[i] = clampDb(g[i]);
        return g;
    }

    public static boolean stageActive(float[] effectiveGains, int stage) {
        for (int i = 0; i < BAND_COUNT; i++) {
            if (BANDS[i].stage() == stage && Math.abs(effectiveGains[i]) > FLAT_EPSILON_DB) return true;
        }
        return false;
    }

    /** Preamp attenuation is applied to the first effect slot. With no EQ or limiter it still needs a carrier. */
    static boolean needsStage(float[] gains, int stage, float preamp, boolean limiter) {
        return stageActive(gains, stage)
                || stage == 0 && !limiter && preamp <= -FLAT_EPSILON_DB && !stageActive(gains, 1);
    }

    public static boolean isFlat(SoundEqConfig config) {
        float[] g = effectiveGains(config);
        return !stageActive(g, 0) && !stageActive(g, 1) && Math.abs(config.preamp) < FLAT_EPSILON_DB;
    }
}
