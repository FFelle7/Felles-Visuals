package dev.felle.visuals.music.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import java.util.Locale;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.argb;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.mix;

/** Camera-facing type for recording. A single block stays within the centre
 * portrait crop. The camera may move continuously without relocating a stage. */
final class StudioLyrics {
    private LyricLine last;
    private LyricsFontStyle lastFont;
    private Phrasing phrasing;
    private Phrasing.Phrase shown;
    private FormattedCharSequence[] words;
    private float[] width, x;
    private float topWidth, bottomWidth;

    private void compose(LyricLine line, Font font, LyricsFontStyle type) {
        last = line;
        lastFont = type;
        phrasing = new Phrasing(line);
        shown = null;
        int n = line.words().size();
        words = new FormattedCharSequence[n];
        width = new float[n];
        x = new float[n];
        for (Phrasing.Phrase phrase : phrasing.phrases) {
            for (int i = phrase.from(); i < phrase.to(); i++) {
                boolean intro = i < phrase.split();
                String word = line.words().get(i).text();
                boolean duet = type == LyricsFontStyle.DUET;
                Style style = LineLayout.style(duet && intro ? LyricsFontStyle.INTER : type);
                if (duet && intro || type == LyricsFontStyle.UPPERCASE) word = word.toUpperCase(Locale.ROOT);
                words[i] = FormattedCharSequence.forward(word, style);
                width[i] = font.width(words[i]);
            }
        }
    }

    private float row(int from, int to) {
        float total = 0;
        for (int i = from; i < to; i++) {
            if (i > from && !last.words().get(i).joinsPrevious()) total += 3.2f;
            x[i] = total + width[i] * .5f;
            total += width[i];
        }
        for (int i = from; i < to; i++) x[i] -= total * .5f;
        return Math.max(1, total);
    }

    void draw(LevelRenderContext context, CameraRenderState camera, Font font,
              MusicVisualizerConfig c, LyricLine line, long time, boolean playing) {
        if (last != line || lastFont != c.fontStyle) compose(line, font, c.fontStyle);
        Phrasing.Phrase phrase = phrasing.at(time);
        if (phrase == null) return;
        if (shown != phrase) {
            shown = phrase;
            topWidth = row(phrase.from(), phrase.split());
            bottomWidth = row(phrase.split(), phrase.to());
        }
        float py = Math.max(.01f, Math.abs(camera.projectionMatrix.m11()));
        float px = Math.max(.01f, Math.abs(camera.projectionMatrix.m00()));
        float depth = 14f;
        float halfHeight = depth / py;
        float limit = Math.min(1.75f * depth / px, halfHeight * .936f);
        boolean duet = c.fontStyle == LyricsFontStyle.DUET;
        boolean script = duet || c.fontStyle == LyricsFontStyle.SCRIPT;
        boolean two = phrase.from() != phrase.split();
        boolean ink = c.fontStyle == LyricsFontStyle.INTER || script;
        float size = c.textScale * (ink ? 1f : 1.24f);
        float top = Math.min(limit / topWidth, halfHeight * (duet ? .0068f : .0095f) * size);
        float main = Math.min(limit / bottomWidth, halfHeight * (script ? .0175f : .014f) * size);
        float height = two ? 8 * top + 8.5f * main : 9 * main;
        float center = Math.clamp(c.verticalPosition, -.94f + height / halfHeight, .94f - height / halfHeight);
        float duration = Math.max(1, phrase.end() - phrase.start());
        float fade = Math.min(120 / c.animationSpeed, duration * .19f);
        float in = LyricsAnimator.easeOutCubic(Math.clamp((time - phrase.start()) / fade,0,1));
        float out = LyricsAnimator.smooth((phrase.end() - time) / fade);
        float alpha = in * out * c.opacity * (playing ? 1f : .74f);
        if (alpha < .1f) return;
        float motion = c.reduceMotion ? 0 : c.animationIntensity;
        int paper = c.textRgb(), accent = c.accentRgb();
        float attack = c.animationStyle == LyricsAnimationStyle.CINEMATIC ? 315 : c.animationStyle == LyricsAnimationStyle.FLOAT ? 222 : 138;
        PoseStack poses = context.poseStack();
        SubmitNodeCollector collector = context.submitNodeCollector();
        poses.pushPose();
        // Cancel only the camera orientation. Projection, FOV changes and the
        // engine's blended glyph atlas are shared with normal world lyrics.
        poses.last().pose().rotate(camera.orientation).translate(0,center*halfHeight,-depth);
        for (int i=phrase.from(); i<phrase.to(); i++) {
            boolean intro = i < phrase.split();
            LyricWord word = line.words().get(i);
            long start = phrasing.reveal.start(i);
            boolean build = c.lyricsReveal == LyricsReveal.WORD_BY_WORD;
            long age = time - (build ? start : phrase.start());
            if (age < 0) continue;
            float settle = LyricsAnimator.easeOutCubic(Math.clamp(age*c.animationSpeed / Math.min(attack,duration*.42f),0,1));
            float light = phrasing.emphasis(i,time);
            if (c.lyricsReveal == LyricsReveal.WHOLE_LINE) light = 0;
            float opacity = alpha * (build ? .24f+.76f*settle : 1);
            if (time < start && c.lyricsReveal == LyricsReveal.HIGHLIGHT) opacity *= .66f;
            if (opacity < .1f) continue;
            float unit = intro ? top : main;
            float emphasis = c.lyricsReactive ? light : 0;
            float bounce = c.animationStyle == LyricsAnimationStyle.KINETIC ? .072f : .028f;
            boolean joined = word.joinsPrevious() || i+1<phrase.to() && line.words().get(i+1).joinsPrevious();
            float grow = joined ? 1 : 1 + (emphasis*bounce - .12f*(1-settle))*motion;
            float offset = two ? intro ? -main*7.7f : top*6.7f : 0;
            float lift = (2.7f*(1-settle)-.58f*emphasis-1.6f*(1-out))*motion;
            if (c.animationStyle == LyricsAnimationStyle.FLOAT) lift += .42f*motion*(float)Math.sin(time*.003+i*.5);
            poses.pushPose();
            poses.last().pose().translate(x[i]*unit,-offset-lift*unit,0).scale(unit*grow,-unit*grow,unit);
            float left = -.5f*width[i];
            float y = intro && duet ? -5 : script ? -5.8f : ink ? -5 : -4;
            int base = intro ? paper : mix(paper,accent,duet?.67f:.16f);
            int face = mix(base, intro || !duet ? accent : paper, light*.94f);
            layer(collector,poses,words[i],left+.17f,y+.65f,-.42f,argb(opacity*.74f,0x050818));
            if (c.glow && !intro && light>.05f) {
                int glow = argb(opacity*(.12f+.15f*light),accent);
                layer(collector,poses,words[i],left-.42f,y-.14f,-.2f,glow);
                layer(collector,poses,words[i],left+.42f,y+.14f,-.2f,glow);
            }
            layer(collector,poses,words[i],left,y,.05f,argb(opacity,face));
            poses.popPose();
        }
        poses.popPose();
    }

    private static void layer(SubmitNodeCollector collector, PoseStack poses, FormattedCharSequence seq,
                              float x, float y, float z, int color) {
        if ((color >>> 24)<26) return;
        poses.pushPose();
        poses.last().pose().translate(0,0,z);
        collector.submitText(poses,x,y,seq,false,Font.DisplayMode.SEE_THROUGH,LightCoordsUtil.FULL_BRIGHT,color,0,0);
        poses.popPose();
    }
}
