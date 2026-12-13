package dev.felle.visuals.weather;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Decides when and where atmospheric lightning strikes, and how bright the sky flash is at any moment.
 * Pure and clock-driven so it can be tested headlessly. Flash safety: return strokes of one strike are at
 * least {@link #STROKE_SPACING_MS} apart and strikes never overlap, so the sky never peaks more than three
 * times in any one second (WCAG 2.3.1 general flash threshold).
 */
public final class LightningScheduler {
    static final long STROKE_SPACING_MS = 350;
    static final long STROKE_DECAY_MS = 90;
    static final long MIN_GAP_MS = 1400;
    static final float SPEED_OF_SOUND = 343f;

    /**
     * One strike: a bolt from the cloud base down to the horizon.
     *
     * @param azimuth       radians around the vertical axis
     * @param topElevation  apparent elevation of the cloud base where the bolt leaves it (radians)
     * @param distance      metres; drives brightness, thunder delay and loudness
     */
    public record Strike(long startMs, int strokes, float azimuth, float topElevation, float distance, float seed, boolean audible) {
        public long endMs() { return startMs + (strokes - 1) * STROKE_SPACING_MS + STROKE_DECAY_MS * 5; }
        public long thunderAtMs() { return startMs + Math.round(distance / SPEED_OF_SOUND * 1000f); }
        public float brightness() { return Math.clamp(1800f / distance, 0.25f, 1f); }
    }

    private final RandomGenerator random;
    private final List<Strike> strikes = new ArrayList<>();
    private long nextStrikeMs = -1;

    public LightningScheduler(RandomGenerator random) { this.random = random; }

    /**
     * Advances the schedule. {@code thunder} is the current thunder level (0..1); higher means more
     * frequent strikes. Returns a strike when one starts at {@code nowMs}, else null.
     */
    public Strike update(long nowMs, float thunder) {
        return update(nowMs, thunder, 1f);
    }

    public Strike update(long nowMs, float thunder, float frequency) {
        strikes.removeIf(strike -> strike.thunderAtMs() + 10_000 < nowMs && strike.endMs() < nowMs);
        if (thunder < 0.25f || frequency <= 0f) { nextStrikeMs = -1; return null; }
        if (nextStrikeMs < 0) nextStrikeMs = nowMs + Math.round(nextInterval(thunder) / Math.clamp(frequency, 0.1f, 2f)) / 2;
        if (nowMs < nextStrikeMs || nowMs < lastEndMs() + MIN_GAP_MS) return null;
        float distance = 350f + (float) Math.pow(random.nextFloat(), 1.6) * 3800f;
        Strike strike = new Strike(nowMs, 1 + random.nextInt(3), random.nextFloat() * (float) (Math.PI * 2),
                0.22f + random.nextFloat() * 0.34f, distance, random.nextFloat() * 1000f, true);
        strikes.add(strike);
        nextStrikeMs = nowMs + Math.round(nextInterval(thunder) / Math.clamp(frequency, 0.1f, 2f));
        return strike;
    }

    /** A strike caused by real (server) lightning: lights the sky toward it but makes no extra sound. */
    public Strike addExternal(long nowMs, float azimuth, float distance) {
        if (nowMs < lastEndMs() + STROKE_SPACING_MS) return null;
        Strike strike = new Strike(nowMs, 1, azimuth, 0.12f + random.nextFloat() * 0.12f, Math.max(60f, distance), random.nextFloat() * 1000f, false);
        strikes.add(strike);
        return strike;
    }

    /** A demonstration strike at a mid distance toward {@code azimuth}, with thunder. Respects the flash spacing. */
    public Strike addPreview(long nowMs, float azimuth) {
        if (nowMs < lastEndMs() + STROKE_SPACING_MS) return null;
        Strike strike = new Strike(nowMs, 2, azimuth, 0.2f, 1100f, random.nextFloat() * 1000f, true);
        strikes.add(strike);
        return strike;
    }

    /** Strike currently lighting the sky (latest one still flashing), or null. */
    public Strike active(long nowMs) {
        Strike latest = null;
        for (Strike strike : strikes) if (strike.startMs() <= nowMs && nowMs <= strike.endMs()) latest = strike;
        return latest;
    }

    /** Flash intensity (0..1) of a strike: sharp return strokes with fast exponential decay. */
    public static float intensity(Strike strike, long nowMs) {
        if (strike == null) return 0f;
        float value = 0f;
        for (int stroke = 0; stroke < strike.strokes(); stroke++) {
            long since = nowMs - (strike.startMs() + stroke * STROKE_SPACING_MS);
            if (since < 0) continue;
            float peak = stroke == 0 ? 1f : 0.7f;
            value = Math.max(value, peak * (float) Math.exp(-since / (double) STROKE_DECAY_MS));
        }
        return value * strike.brightness();
    }

    /** Strikes whose thunder should play between (fromMs, toMs]. */
    public List<Strike> thunderDue(long fromMs, long toMs) {
        List<Strike> due = new ArrayList<>();
        for (Strike strike : strikes) if (strike.audible() && strike.thunderAtMs() > fromMs && strike.thunderAtMs() <= toMs) due.add(strike);
        return due;
    }

    private long lastEndMs() {
        long end = Long.MIN_VALUE / 2;
        for (Strike strike : strikes) end = Math.max(end, strike.endMs());
        return end;
    }

    private long nextInterval(float thunder) {
        double mean = 17_000 - 12_000 * Math.clamp(thunder, 0f, 1f);
        return Math.round(2_000 + -Math.log(1 - random.nextDouble()) * mean);
    }
}
