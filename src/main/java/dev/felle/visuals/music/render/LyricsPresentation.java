package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.LyricsMode;
import dev.felle.visuals.music.config.MusicVisualizerConfig;

/**
 * Per-mode composition and motion budget. Screen values are fractions of the view's half extent
 * (0 = crosshair, 1 = edge); depths are font units. Lines alternate between two lanes of one stage,
 * so the active line and the dimmed previous line never share a spot.
 *
 * @param centerY         stage centre above the crosshair
 * @param maxCenterY      highest stage centre when lifting the stage above the horizon
 * @param laneOffset      vertical distance of each lane from the stage centre
 * @param laneHalfHeight  half height reserved for one line
 * @param halfWidth       half width available to a line
 * @param laneShiftX      loose horizontal stagger between the two lanes
 * @param jitterX         per-line horizontal variation
 * @param rollDegrees     in-plane tilt
 * @param yawDegrees      turn of the text plane, bringing one end of a line slightly nearer
 * @param textScale       apparent lettering size
 * @param opacity         overall visibility
 * @param motion          multiplier on the animation intensity
 * @param wordDepth       static per-word depth variation
 * @param curvature       cylindrical bend of long lines
 * @param upcomingFloor   visibility of an upcoming line before its entrance begins
 * @param dissolveSeconds how long a completed phrase takes to dissolve
 * @param glow            soft halo strength
 */
public record LyricsPresentation(float centerY, float maxCenterY, float laneOffset, float laneHalfHeight, float halfWidth,
                                 float laneShiftX, float jitterX, float rollDegrees, float yawDegrees, float textScale,
                                 float opacity, float motion, float wordDepth, float curvature, float upcomingFloor,
                                 float dissolveSeconds, float glow) {
    /** Small, faint and high: never near the crosshair, comfortable to read while fighting. */
    public static final LyricsPresentation AMBIENT = new LyricsPresentation(0.58f, 0.66f, 0.085f, 0.075f, 0.50f,
            0.04f, 0.02f, 0.6f, 2f, 0.78f, 0.80f, 0.55f, 2.5f, 0.35f, 0f, 0.9f, 0.5f);
    /** The full 3D stage: larger lettering, stronger depth and longer, more expressive fades. */
    public static final LyricsPresentation CINEMATIC = new LyricsPresentation(0.38f, 0.58f, 0.12f, 0.11f, 0.66f,
            0.07f, 0.03f, 1.5f, 7f, 1f, 1f, 1f, 6f, 1f, 0.11f, 1.4f, 1f);

    public static LyricsPresentation of(LyricsMode mode) { return mode == LyricsMode.AMBIENT ? AMBIENT : CINEMATIC; }

    public static boolean reducedMotion(MusicVisualizerConfig config) { return config.reduceMotion; }

    /** Lowest on-screen height of the stage centre before new lines start a fresh stage. */
    public float minStageY() { return centerY * 0.55f; }
}
