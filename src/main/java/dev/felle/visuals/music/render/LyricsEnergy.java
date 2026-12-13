package dev.felle.visuals.music.render;

import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.Lyrics;
import java.util.Arrays;
import java.util.Locale;

/**
 * A slow 0 (quiet) .. 1 (powerful) estimate that only shapes lettering size: delicate when quiet, slightly
 * larger with a controlled expansion when powerful, judged from lyric timing density relative to the song.
 * It never pulses.
 */
public final class LyricsEnergy {
    public static final float NEUTRAL = 0.5f, QUIET = 0.3f;
    private static final float DEFAULT_RATE = 2.2f, SMOOTHING_S = 1.4f;

    private LyricsEnergy() {}

    /** Displayed words per second over the line's visible span. */
    public static float wordRate(LyricLine line) {
        if (line == null || line.isBreak()) return 0;
        float seconds = Math.max(0.6f, (LyricsTimeline.displayEnd(line) - line.startMs()) / 1000f);
        return line.words().size() / seconds;
    }

    /** Median word rate of the song's lines: the reference for quiet and powerful. */
    public static float songRate(Lyrics lyrics) {
        if (lyrics == null) return DEFAULT_RATE;
        float[] rates = new float[lyrics.lines().size()];
        int count = 0;
        for (LyricLine line : lyrics.lines()) if (!line.isBreak()) rates[count++] = wordRate(line);
        if (count == 0) return DEFAULT_RATE;
        Arrays.sort(rates, 0, count);
        float median = rates[count / 2];
        return median > 0.1f ? median : DEFAULT_RATE;
    }

    /** Dense or emphatic (exclaimed, capitalised) lines read as powerful, sparse lines as quiet. */
    public static float lineEnergy(LyricLine line, float songRate) {
        if (line == null || line.isBreak()) return QUIET;
        float ratio = wordRate(line) / Math.max(0.1f, Float.isFinite(songRate) ? songRate : DEFAULT_RATE);
        float energy = 0.5f + 0.6f * (float) (Math.log(Math.max(0.05f, ratio)) / Math.log(2));
        String text = line.text();
        if (text.indexOf('!') >= 0) energy += 0.15f;
        if (text.length() > 3 && text.equals(text.toUpperCase(Locale.ROOT)) && !text.equals(text.toLowerCase(Locale.ROOT)))
            energy += 0.15f;
        return Math.clamp(energy, 0f, 1f);
    }

    /** The energy the display eases toward this frame. */
    public static float target(LyricLine active, float songRate) {
        return active == null ? QUIET : lineEnergy(active, songRate);
    }

    /** Frame-rate independent easing; changes take over a second, so lettering never jumps. */
    public static float smooth(float current, float target, float dt) {
        if (!Float.isFinite(current)) current = NEUTRAL;
        if (!Float.isFinite(target) || !(dt > 0)) return current;
        return current + (target - current) * (1 - (float) Math.exp(-dt / SMOOTHING_S));
    }

    /** Lettering scale: 0.9 when quiet up to 1.08 when powerful. */
    public static float scale(float energy) {
        return 0.9f + 0.18f * (Float.isFinite(energy) ? Math.clamp(energy, 0f, 1f) : NEUTRAL);
    }

    /** A powerful line grows by at most 3.5% while it is held, easing out over a few seconds. */
    public static float expansion(float energy, float secondsActive) {
        float power = Float.isFinite(energy) ? Math.clamp((energy - 0.5f) * 2, 0f, 1f) : 0;
        float held = Float.isFinite(secondsActive) ? Math.clamp(secondsActive / 2.5f, 0f, 1f) : 0;
        return 1 + 0.035f * power * LyricsAnimator.easeOutCubic(held);
    }
}
