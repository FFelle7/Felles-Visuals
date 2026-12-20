package dev.felle.visuals.music.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.FormattedCharSequence;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.argb;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.mix;
import static dev.felle.visuals.music.render.StudioLyrics.layer;

/** One optical centre for every word. Only the active word needs measuring
 * or submitting, even for long, densely timed lines. */
final class SoloLyrics {
    private LyricLine last;
    private SoloTiming timing;
    private SoloTiming.Cue measured;
    private LyricsFontStyle face;
    private FormattedCharSequence glyphs;
    private float width, baseline, size;
    private boolean pen;

    SoloTiming.Cue at(LyricLine line, long time) {
        if (last != line) {
            last = line;
            timing = new SoloTiming(line);
        }
        return timing.at(time);
    }

    private void measure(Font font, SoloTiming.Cue cue, LyricsFontStyle type) {
        measured = cue;
        face = type;
        boolean duet = type == LyricsFontStyle.DUET;
        pen = type == LyricsFontStyle.SCRIPT || duet && cue.held();
        boolean sans = type == LyricsFontStyle.INTER || duet && !pen;
        String word = cue.text();
        if (duet && !pen || type == LyricsFontStyle.UPPERCASE) word = word.toUpperCase(Locale.ROOT);
        glyphs = FormattedCharSequence.forward(word, LineLayout.style(sans ? LyricsFontStyle.INTER : type));
        width = Math.max(1, font.width(glyphs));
        baseline = pen ? -5.8f : sans ? -5 : -4;
        size = pen ? 1.48f : sans ? 1 : 1.12f;
    }

    void draw(PoseStack poses, SubmitNodeCollector collector, Font font, MusicVisualizerConfig c,
              SoloTiming.Cue cue, long time, float alpha, float base, float maxWidth,
              float maxHeight, float motion) {
        if (cue != measured || face != c.fontStyle) measure(font, cue, c.fontStyle);
        float duration = cue.end() - cue.start();
        float age = time - cue.start(), remaining = cue.end() - time;
        boolean quick = c.animationStyle == LyricsAnimationStyle.KINETIC;
        boolean drift = c.animationStyle == LyricsAnimationStyle.FLOAT;
        float attack = Math.min(duration * .47f, (quick ? 155 : drift ? 230 : 340) / c.animationSpeed);
        float progress = Math.clamp(age / attack, 0, 1);
        float arrive = LyricsAnimator.easeOutCubic(progress);
        float release = 1 - LyricsAnimator.smooth(remaining / Math.min(duration * .22f, (quick ? 72 : 146) / c.animationSpeed));
        float strike = (float)Math.sin(progress * Math.PI);
        float sustain = (float)Math.sin(Math.PI * age / duration);
        float accent = c.lyricsReactive && !c.reduceMotion ? strike : 0;
        // A short syllable must read clearly on its very first frame. Reserve
        // full fades for sustained notes and the softer animation preset.
        float fade = Math.clamp((duration-210) / 480f, 0, 1);
        float entrance = quick ? .23f*fade : .83f*fade;
        alpha *= c.opacity * (1 - entrance*(1-arrive)) * (1 - release*fade*(cue.held() ? .94f : .43f));
        if (alpha < .1f) return;
        float amount = c.reduceMotion ? 0 : c.animationIntensity*motion;
        float rise = (quick ? 1.05f : drift ? 1.7f : .6f)*(1-arrive) - .68f*release;
        if (drift) rise -= .66f*sustain;
        float swell = quick ? -.135f*(1-arrive) + .061f*accent : -.048f*(1-arrive);
        swell += (cue.held() ? .045f : .016f)*sustain - .035f*release;
        float scale = Math.min(base * size * (1 + amount*swell),
                Math.min(maxWidth/(width + (pen ? 2.8f : 1.6f)), maxHeight/(pen ? 15 : 12)));
        if (scale <= 0) return;
        poses.pushPose();
        poses.last().pose().translate(0,-rise*amount*scale,0).scale(scale,-scale,scale);
        int ink = c.textRgb(), colour = c.accentRgb();
        float tone = cue.held() ? .7f - .31f*accent : .04f + .27f*accent;
        int core = mix(ink, colour, tone);
        float x = -width*.5f;
        layer(collector,poses,glyphs,x+.11f,baseline+.43f,-.46f,argb(.72f*alpha,0x040612));
        if (c.glow) {
            int halo = argb(alpha*(.14f + .11f*accent),colour);
            layer(collector,poses,glyphs,x-.38f,baseline-.16f,-.25f,halo);
            layer(collector,poses,glyphs,x+.38f,baseline+.16f,-.25f,halo);
        }
        // A slightly heavier ink edge keeps fine handwriting intact in compressed clips.
        if (pen || face == LyricsFontStyle.INTER || face == LyricsFontStyle.DUET)
            layer(collector,poses,glyphs,x+.16f,baseline+.055f,-.08f,argb(.94f*alpha,core));
        layer(collector,poses,glyphs,x,baseline,.03f,argb(alpha,core));
        poses.popPose();
    }
}
