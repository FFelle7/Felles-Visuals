package dev.felle.visuals.music.render;

/**
 * The three lyric visibility levels. The active line is fully visible; the previous line settles to
 * about a third and dissolves after a musical pause, a long hold or when its lane is needed; the
 * upcoming line stays almost invisible until its entrance begins shortly before it is sung.
 */
public final class LyricsVisibility {
    public static final float ACTIVE = 1f, PREVIOUS = 0.3f, UPCOMING_PEAK = 0.3f;
    /** Time for a finished line to settle from active to previous. */
    public static final float PREVIOUS_FADE_S = 0.45f;
    /** A previous line lingers this long into an instrumental gap, then dissolves. */
    public static final float GAP_HOLD_S = 1.4f;
    public static final float MAX_HOLD_S = 7f;
    /** The upcoming line's entrance begins this long before its first word. */
    public static final long ENTRANCE_LEAD_MS = 650;

    private LyricsVisibility() {}

    /** Level of a line {@code seconds} after it stopped being active (before any dissolve). */
    public static float previous(float seconds) {
        float t = Float.isFinite(seconds) ? Math.clamp(seconds / PREVIOUS_FADE_S, 0f, 1f) : 1f;
        return ACTIVE + (PREVIOUS - ACTIVE) * LyricsAnimator.smooth(t);
    }

    /** Level of an upcoming line {@code msUntilStart} before it is sung; {@code floor} is its resting visibility. */
    public static float upcoming(long msUntilStart, float floor, long leadMs) {
        float resting = Float.isFinite(floor) ? Math.clamp(floor, 0f, UPCOMING_PEAK) : 0;
        if (leadMs <= 0 || msUntilStart >= leadMs) return resting;
        float t = 1 - Math.max(0, msUntilStart) / (float) leadMs;
        return resting + (UPCOMING_PEAK - resting) * LyricsAnimator.smooth(t);
    }

    /**
     * Whether a held previous line should start dissolving.
     *
     * @param lineActive whether any line is currently active (false during instrumental gaps)
     * @param laneNeeded whether the upcoming line, which shares this lane, is about to enter
     */
    public static boolean shouldDissolve(float seconds, boolean lineActive, boolean laneNeeded) {
        return seconds >= MAX_HOLD_S || !lineActive && seconds >= GAP_HOLD_S || laneNeeded && seconds >= PREVIOUS_FADE_S;
    }
}
