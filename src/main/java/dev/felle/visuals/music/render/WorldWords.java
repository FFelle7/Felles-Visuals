package dev.felle.visuals.music.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.LyricsLayout;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import java.util.Locale;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.argb;
import static dev.felle.visuals.music.render.Lyrics3DRenderer.mix;
import static dev.felle.visuals.music.render.LyricsAnimator.easeOutCubic;
import static dev.felle.visuals.music.render.LyricsAnimator.smooth;
import static dev.felle.visuals.music.render.StudioLyrics.layer;

/** Studio words live at fixed world coordinates. A turn can open a fresh
 * composition for the next cue without pulling earlier words along. */
final class WorldWords {
    private static final int LIMIT = 6;
    private static final float DISTANCE = 12f;
    private LyricLine last;
    private SoloTiming timing;
    private LyricsLayout layout;
    private LyricsFontStyle face;
    private boolean portrait, still;
    private float textScale, vertical;
    private int first, end, lastOnset = -1;
    private int[] breaks;
    private final Quaternionf inverse = new Quaternionf();
    private final Vector3f view = new Vector3f();

    private static final class Word {
        SoloTiming.Cue cue;
        FormattedCharSequence text;
        float width, baseline, unit, depth;
        double x, y, z;
        final Quaternionf rotation = new Quaternionf();
    }

    private final Word[] words = new Word[LIMIT];
    private WorldWordPlan.Spot[] spots;

    WorldWords() {
        for (int i=0; i<LIMIT; i++) words[i] = new Word();
    }

    void clear() {
        last = null;
        timing = null;
        breaks = null;
        end = first = 0;
    }

    // Break on pauses first, then balance long passages so a seven-word
    // line doesn't leave a lone word on a second empty stage.
    private void start(LyricLine line) {
        last = line;
        timing = new SoloTiming(line);
        breaks = new int[timing.size()];
        int from = 0;
        while (from < timing.size()) {
            int to = from+1;
            while (to < timing.size() && timing.get(to).start()-timing.get(to-1).end() < 380) to++;
            int pages = (to-from+LIMIT-1)/LIMIT;
            while (from < to) {
                int next = from + (to-from+pages-1)/pages;
                java.util.Arrays.fill(breaks, from, next, next);
                from = next;
                pages--;
            }
        }
        first = end = 0;
    }

    private void compose(Font font, MusicVisualizerConfig c, int seed, int ordinal, float halfWidth) {
        layout = c.lyricsLayout;
        face = c.fontStyle;
        portrait = c.portraitFraming;
        still = c.reduceMotion;
        textScale = c.textScale;
        vertical = c.verticalPosition;
        first = ordinal;
        end = breaks[first];
        while (first > 0 && breaks[first-1] == end) first--;
        float[] widths = new float[end-first];
        for (int i=0; i<widths.length; i++) {
            Word w = words[i];
            w.cue = timing.get(first+i);
            LyricsFontStyle type = face == LyricsFontStyle.DUET
                    ? w.cue.held() ? LyricsFontStyle.SCRIPT : LyricsFontStyle.INTER : face;
            String value = w.cue.text();
            if (type == LyricsFontStyle.UPPERCASE || type == LyricsFontStyle.INTER
                    && (layout == LyricsLayout.SCATTER || face == LyricsFontStyle.DUET))
                value = value.toUpperCase(Locale.ROOT);
            w.text = FormattedCharSequence.forward(value,LineLayout.style(type));
            w.width = widths[i] = Math.max(1,font.width(w.text));
            w.baseline = type == LyricsFontStyle.SCRIPT ? -5.8f : type == LyricsFontStyle.INTER ? -5 : -4;
        }
        spots = WorldWordPlan.arrange(layout,seed+first/2,widths,Math.min(halfWidth,1.9f),
                textScale,vertical,still);
    }

    /** Capture the unplaced portion together to preserve the arc's spacing.
     * The relative offset is small even at the edge of a large world. */
    private void place(CameraRenderState camera, int from, float py) {
        for (int i=from; i<end-first; i++) {
            Word w = words[i];
            WorldWordPlan.Spot p = spots[i];
            w.depth = DISTANCE*p.depth();
            float half = w.depth/py;
            camera.orientation.transform(view.set(p.x()*half,p.y()*half,-w.depth));
            w.x = camera.pos.x + view.x;
            w.y = camera.pos.y + view.y;
            w.z = camera.pos.z + view.z;
            // Partially turn the outer words toward the listener. Compensate
            // for the horizontal expansion near the edge of wide fields of view.
            float angle = (float)Math.atan(p.x()/py);
            w.rotation.set(camera.orientation).rotateY(-angle*.68f)
                    .rotateX(.42f*(float)Math.atan(p.y()/py)).rotateZ(p.roll());
            w.unit = half*p.scale()*(1-.38f*angle*angle);
        }
    }

    private float depth(Word w, CameraRenderState camera) {
        view.set((float)(w.x-camera.pos.x),(float)(w.y-camera.pos.y),(float)(w.z-camera.pos.z));
        inverse.transform(view);
        return -view.z;
    }

    private boolean fits(Word w, CameraRenderState camera, float py, float halfWidth) {
        float d = depth(w,camera);
        if (d < w.depth*.62f || d > w.depth*1.65f) return false;
        return (Math.abs(view.x)+w.unit*w.width*.52f)*py < d*halfWidth*.94f
                && (Math.abs(view.y)+w.unit*6)*py < d*.94f;
    }

    void draw(LevelRenderContext context, CameraRenderState camera, Font font,
              MusicVisualizerConfig c, LyricLine line, int index, long time, boolean playing) {
        if (line != last) start(line);
        int low=0, high=timing.size();
        while (low < high) {
            int middle = (low+high) >>> 1;
            if (timing.get(middle).start() <= time) low = middle+1;
            else high = middle;
        }
        int ordinal = low-1;
        if (ordinal < 0) return;
        boolean single = c.lyricsReveal == LyricsReveal.SINGLE;
        boolean build = c.lyricsReveal == LyricsReveal.WORD_BY_WORD;
        if (single && time >= timing.get(ordinal).end()) return;
        float py = Math.max(.01f, Math.abs(camera.projectionMatrix.m11()));
        float halfWidth = py / Math.max(.01f, Math.abs(camera.projectionMatrix.m00()));
        if (c.portraitFraming) halfWidth = Math.min(halfWidth,9f/16f);
        inverse.set(camera.orientation).conjugate();
        if (ordinal < first || ordinal >= end || layout != c.lyricsLayout || face != c.fontStyle
                || portrait != c.portraitFraming || still != c.reduceMotion
                || vertical != c.verticalPosition || textScale != c.textScale) {
            compose(font,c,index,ordinal,halfWidth);
            place(camera,0,py);
        } else if (ordinal != lastOnset && (single || build)
                && !fits(words[ordinal-first],camera,py,halfWidth)) {
            place(camera,ordinal-first,py);
        }
        lastOnset = ordinal;
        long start = timing.get(first).start();
        long finish = timing.get(end-1).end();
        if (time >= finish) return;
        int count = single || build ? ordinal-first+1 : end-first;
        for (int i=single?ordinal-first:0; i<count; i++) {
            Word w = words[i];
            float d = depth(w,camera);
            if (d < w.depth*.24f || Math.abs(view.x)*py > d*halfWidth*1.6f || Math.abs(view.y)*py > d*1.4f) continue;
            float visibility = smooth((d/w.depth-.24f)/.28f)*c.opacity*(playing ? 1f : .76f);
            long born = single || build ? w.cue.start() : start;
            long until = single ? w.cue.end() : finish;
            if (layout == LyricsLayout.SCATTER && build) until = Math.min(until,w.cue.end()+2150);
            if (time >= until) continue;
            paint(context,camera,c,w,time,born,until,visibility);
        }
    }

    private void paint(LevelRenderContext context, CameraRenderState camera, MusicVisualizerConfig c,
                       Word w, long time, long born, long until, float alpha) {
        boolean scatter = layout == LyricsLayout.SCATTER;
        boolean drift = c.animationStyle == LyricsAnimationStyle.FLOAT;
        boolean quick = c.animationStyle == LyricsAnimationStyle.KINETIC;
        float duration = Math.max(1,until-born);
        float age = time-born;
        float attack = Math.min(duration*.38f,(quick ? 172 : drift ? 242 : 330)/c.animationSpeed);
        float t = Math.clamp(age/attack,0,1);
        float arrival = easeOutCubic(t);
        float fade = Math.min(duration*.22f,(quick ? 156 : 250)/c.animationSpeed);
        float release = 1-smooth((until-time)/fade);
        boolean pending = time < w.cue.start();
        boolean sung = !pending && time < w.cue.end() && c.lyricsReveal != LyricsReveal.WHOLE_LINE;
        float light = sung ? smooth((time-w.cue.start())/65f)*smooth((w.cue.end()-time)/100f) : 0;
        float motion = c.reduceMotion ? 0 : c.animationIntensity;
        float impulse = quick && c.lyricsReactive ? (float)Math.sin(t*Math.PI) : 0;
        alpha *= (1-release)*(1-(quick?.62f:.94f)*(1-arrival));
        if (pending && c.lyricsReveal == LyricsReveal.HIGHLIGHT) alpha *= .59f;
        if (alpha < .1f) return;
        float expand = (scatter?.21f:.079f)*(arrival-1) + impulse*(scatter?.085f:.022f);
        if (c.lyricsReactive) expand += light*(scatter?.046f:.015f);
        float scale = w.unit*(1+expand*motion);
        float lift = (arrival-1)*(scatter?2.45f:1.55f) + release*1.35f;
        if (drift) lift += .49f*(float)Math.sin(age*.004*c.animationSpeed);
        PoseStack poses = context.poseStack();
        SubmitNodeCollector out = context.submitNodeCollector();
        poses.pushPose();
        poses.last().pose().translate((float)(w.x-camera.pos.x),(float)(w.y-camera.pos.y),(float)(w.z-camera.pos.z))
                .rotate(w.rotation).translate(0,w.unit*lift*motion,0).scale(scale,-scale,scale);
        int ink = c.textRgb(), accent = c.accentRgb();
        float blend = scatter ? .13f+.84f*light : .04f+.67f*light;
        int front = mix(ink,accent,blend);
        float x = -w.width*.5f, y = w.baseline;
        float edge = scatter ? 1.08f : .58f;
        layer(out,poses,w.text,x+edge*.37f,y+edge,-.72f,argb(alpha*.84f,0x040516));
        if (scatter) {
            int side = mix(0x0C0D27,accent,.29f);
            layer(out,poses,w.text,x+.17f,y+.61f,-.41f,argb(alpha,side));
        }
        if (c.glow && light>.10f) {
            int halo = argb(alpha*(.14f+.10f*light),accent);
            layer(out,poses,w.text,x-.43f,y-.18f,-.25f,halo);
            layer(out,poses,w.text,x+.43f,y+.18f,-.22f,halo);
        }
        if (w.baseline != -4) layer(out,poses,w.text,x+(w.baseline == -5 ? .28f : .16f),y+.056f,-.08f,argb(alpha*.94f,front));
        layer(out,poses,w.text,x,y,.04f,argb(alpha,front));
        poses.popPose();
    }
}
