package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.LyricsAnimationStyle;

/**
 * Pure motion curves for the lyric presets. Reveal timing comes from the song clock (so animation
 * follows seeks and pauses exactly); continuous floating uses a separate wall-clock phase. Every
 * displacement is multiplied by intensity, so intensity 0 yields static typography.
 */
public final class LyricsAnimator {
    private LyricsAnimationStyle style = LyricsAnimationStyle.KINETIC;
    private float speed = 1, intensity = 1;

    public void configure(LyricsAnimationStyle style, float speed, float intensity) {
        this.style = style;
        this.speed = Math.max(0.05f, speed);
        this.intensity = intensity;
    }

    public LyricsAnimationStyle style() { return style; }

    /** Final accessibility pass, after the base reveal and exit have contributed. */
    public static void reduceMotion(WordPose out) {
        out.x = out.y = out.z = out.rotation = 0;
        out.scale = 1;
    }

    /** Presentation-only cascade between words of a line without word timestamps. */
    public long untimedStaggerMs() {
        return Math.round(switch (style) { case FLOAT -> 70; case KINETIC -> 55; case CINEMATIC -> 110; } / speed);
    }

    /** Gentle entrance cascade across a word-timed line; each word's own timing then drives its emphasis. */
    public long timedCascadeMs() { return Math.round(35 / speed); }

    /** How long a line takes to appear or leave, in milliseconds of real time. */
    public float lineTransitionMs() {
        return switch (style) { case FLOAT -> 450f; case KINETIC -> 320f; case CINEMATIC -> 950f; } / speed;
    }

    /** How long one word takes to fade in, in milliseconds of song time. */
    public float entranceMs() {
        return switch (style) { case FLOAT -> 520f; case KINETIC -> 380f; case CINEMATIC -> 1000f; };
    }

    /**
     * Visibility of a word-timed word before it is sung and after it has been sung. The whole active line
     * stays readable; the word being sung is brightest.
     */
    public static final float PENDING = 0.58f, SUNG = 0.9f;

    /**
     * Words fade in and settle; the word being sung gets a subtle lift, brightness and tint. No preset
     * spins, bounces or moves a word toward the camera by more than a font unit or so.
     *
     * @param sinceRevealMs song time since this word's entrance (negative = not yet entered)
     * @param index         word index within the line (phase offsets)
     * @param timeSeconds   wall-clock phase for idle floating
     * @param sung          0..1 progress through the word's own timing (word-timed lines only)
     * @param wordTimed     whether the line has provider word timestamps
     */
    public void word(WordPose out, long sinceRevealMs, int index, double timeSeconds, float sung, boolean wordTimed) {
        out.reset();
        float i = intensity, gentle = Math.min(1, i);
        float entrance = progress(sinceRevealMs, entranceMs());
        float e = style == LyricsAnimationStyle.CINEMATIC ? easeInOutSine(entrance) : easeOutCubic(entrance);
        float s = Float.isFinite(sung) ? Math.clamp(sung, 0f, 1f) : 0;
        // Emphasis rises as a word starts and relaxes as it ends; untimed lines touch each word as it lands.
        float emphasis = wordTimed
                ? (s <= 0 || s >= 1 ? 0 : smooth(s * 5) * (1 - smooth((s - 0.7f) / 0.3f)))
                : sinceRevealMs < 0 ? 0 : 1 - smooth(progress(sinceRevealMs, 900));
        float level = !wordTimed ? 1 : s <= 0 ? PENDING
                : PENDING + (1 - PENDING) * smooth(s * 5) - (1 - SUNG) * smooth((s - 0.7f) / 0.3f);
        out.alpha = sinceRevealMs < 0 ? 0 : e * level;
        out.highlight = wordTimed ? Math.max(emphasis, s >= 1 ? 0.25f : 0) : emphasis * 0.6f;
        out.glow = e * (0.35f + 0.65f * emphasis);
        switch (style) {
            case FLOAT -> {
                out.y = (1 - e) * 3f * i + (float) Math.sin(timeSeconds * 1.1 + index * 0.6) * 0.45f * i - 0.7f * emphasis * i;
                out.x = (float) Math.sin(timeSeconds * 0.5 + index * 1.7) * 0.25f * i;
                out.scale = 0.97f + 0.03f * e + 0.03f * emphasis * gentle;
            }
            case KINETIC -> {
                out.y = (1 - e) * 1.5f * i - 1.1f * emphasis * i;
                out.z = -(1 - e) * 4f * i + 1.2f * emphasis * i;
                out.scale = 0.98f + 0.02f * e + 0.045f * emphasis * gentle;
            }
            case CINEMATIC -> {
                out.z = -(1 - e) * 12f * i;
                out.x = (float) Math.sin(timeSeconds * 0.32 + 0.4) * 0.6f * i;
                out.y = (float) Math.sin(timeSeconds * 0.45 + index * 0.2) * 0.3f * i - 0.5f * emphasis * i;
                out.scale = 1 + 0.03f * emphasis * gentle;
            }
        }
    }

    /** Slowly dissolves a completed phrase on top of the word pose; {@code progress} 0 = present, 1 = gone. */
    public void exit(WordPose out, float progress, int index) {
        float p = Math.clamp(progress, 0f, 1f), i = intensity;
        // Words dissolve slightly out of step; every word is gone at progress 1.
        float e = easeInOutSine(Math.clamp(p * 1.25f - (index % 3) * 0.1f, 0f, 1f));
        switch (style) {
            case FLOAT -> out.y -= 2.5f * e * i;
            case KINETIC -> out.y += 1.2f * e * i;
            case CINEMATIC -> out.z -= 8f * e * i;
        }
        out.alpha *= 1 - e;
        out.glow *= 1 - e;
        out.highlight *= 1 - e;
    }

    private float progress(long sinceMs, float durationMs) {
        if (sinceMs <= 0) return 0;
        return Math.min(1f, sinceMs * speed / durationMs);
    }

    static float easeOutCubic(float t) { float u = 1 - t; return 1 - u * u * u; }
    static float easeInCubic(float t) { return t * t * t; }
    static float easeInOutSine(float t) { return (float) (-(Math.cos(Math.PI * t) - 1) / 2); }
    static float smooth(float t) { t = Math.clamp(t, 0f, 1f); return t * t * (3 - 2 * t); }
}
