package dev.felle.visuals.music.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.LyricsFontStyle;
import dev.felle.visuals.music.config.LyricsMode;
import dev.felle.visuals.music.config.LyricsLayout;
import dev.felle.visuals.music.config.LyricsReveal;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LyricLine;
import dev.felle.visuals.music.lyrics.LyricWord;
import dev.felle.visuals.music.lyrics.Lyrics;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Lyric phrases composed on a loose stage of two lanes, fixed in the world above the crosshair and
 * the horizon. Each phrase keeps its world position from preview to dissolve, so walking or turning
 * shifts the perspective naturally; words sit at slightly different depths. New lines join the stage
 * while it is comfortably in view and start a fresh stage ahead otherwise. The active line is fully
 * visible, the previous line settles to about a third and the upcoming line stays almost invisible
 * until its entrance ({@link LyricsVisibility}). Drawn through terrain for legibility, without shader packs.
 *
 * <p>Render-thread only. Reads the immutable {@link PlaybackSnapshot}; per-frame work reuses
 * slots, layouts and the pose object, allocating only when a new line appears.
 */
public final class Lyrics3DRenderer {
    /** Font unit size as a fraction of the view's half height (a 9-unit line ≈ 4.7% of screen height at 1x). */
    private static final float UNIT_PER_HALF_HEIGHT = 0.0105f;
    private static final long TITLE_CARD_MS = 4200;
    private static final float[] HALO_OFFSETS = {0.45f, 0, -0.45f, 0, 0, 0.45f, 0, -0.45f};
    private static final int SHADOW = 0x0A0816, LAVENDER = 0xE6DEFF;
    /** Word by word: a finished line lifts out of the way of the next one and is gone in about half a second. */
    private static final float LIFT_SECONDS = 0.3f, FADE_DELAY_SECONDS = 0.12f, FADE_SECONDS = 0.34f;
    private static final float WORD_GROW_MS = 170f, WORD_START_SCALE = 0.72f;
    /** Elevation of the virtual view used by "only in the sky" (Minecraft pitch: negative looks up). */
    private static final float SKY_ONLY_PITCH = -32f;

    private final LyricsAnimator animator = new LyricsAnimator();
    private final WordPose pose = new WordPose();
    private final Slot[] slots = {new Slot(), new Slot(), new Slot(), new Slot()};
    private final Slot preview = new Slot();
    private Stage stage;
    private LyricsMode stageMode;
    private Placement titlePlacement;
    private Object anchorLevel, anchorDimension;
    private long lastFrameNanos;
    private double phase;
    private final WorldWords worldWords = new WorldWords();
    private final StudioLyrics studio = new StudioLyrics();
    private final SoloLyrics solo = new SoloLyrics();
    private LyricLine anchorLine;
    private Placement soloPlacement;
    private LyricsReveal lastReveal;
    private long lastSeek = Long.MIN_VALUE;
    private float lastScale;
    private long generation = Long.MIN_VALUE;
    private long trackSeed;
    private Slot current;
    private LineLayout titleLayout, artistLayout;
    private long titleCardStartNanos;
    private Lyrics energyLyrics;
    private float songRate = 1, energy = LyricsEnergy.NEUTRAL;

    /** Explicit relocation: the next lines start a fresh stage ahead; outgoing phrases finish in place. */
    public void resetAnchor() {
        worldWords.clear();
        soloPlacement = null;
        stage = null;
        titlePlacement = null;
        if (current != null) current.placement = null;
        preview.placement = null;
    }

    /** Blended see-through rendering for our grayscale font atlas, with smooth subpixel sampling. */
    public static RenderType blendedLyricsType(Identifier atlas) {
        return RenderType.create("fellesvisuals_lyrics_blended", RenderSetup.builder(RenderPipelines.GUI_TEXT_GRAYSCALE)
                .withTexture("Sampler0", atlas, () -> RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
                .createRenderSetup());
    }

    private static final class Slot {
        LyricLine line;
        int index = -1;
        LineLayout layout;
        Placement placement;
        /** presence: seek/resume crossfade; level: visibility tier; exit: dissolve progress; carry: preview hand-over floor. */
        float presence, level = 1, exit, exitAge, age, carry, energy = LyricsEnergy.NEUTRAL;
        boolean used, exiting, dissolving;

        void start(LyricLine line, int index) {
            this.line = line;
            this.index = index;
            this.used = true;
            this.exiting = false;
            this.dissolving = false;
            this.presence = 0;
            this.level = 1;
            this.exit = 0;
            this.exitAge = 0;
            this.age = 0;
            this.carry = 0;
            this.layout = null;
            this.placement = null;
        }
    }

    public void render(LevelRenderContext context, PlaybackSnapshot snapshot, MusicVisualizerConfig config) {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0 : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
        lastFrameNanos = now;
        if (snapshot.playing() && !config.reduceMotion) phase += dt * config.animationSpeed;
        LyricsPresentation look = LyricsPresentation.of(config.lyricsMode);
        boolean reduced = LyricsPresentation.reducedMotion(config);
        animator.configure(config.animationStyle, config.animationSpeed, config.animationIntensity * look.motion());

        Minecraft minecraft = Minecraft.getInstance();
        Object level = minecraft.level;
        Object dimension = minecraft.level == null ? null : minecraft.level.dimension();
        boolean worldChanged = level != anchorLevel || !Objects.equals(dimension, anchorDimension);
        boolean show = config.enabled && config.showLyrics && config.worldLyrics && snapshot.hasTrack();
        if (snapshot.trackGeneration() != generation || worldChanged) {
            generation = snapshot.trackGeneration();
            trackSeed = snapshot.hasTrack() ? snapshot.track().identity().hashCode() : 0;
            anchorLevel = level;
            anchorDimension = dimension;
            titlePlacement = null;
            stage = null;
            clearAll();
            if (config.lyricsMode != LyricsMode.STUDIO && config.lyricsReveal != LyricsReveal.SINGLE) prepareTitleCard(snapshot, now);
        }
        if (config.lyricsMode != stageMode || config.lyricsReveal != lastReveal || snapshot.seekGeneration() != lastSeek || lastScale != config.textScale) {
            if ((config.lyricsMode != stageMode && stageMode != null) || (lastSeek != Long.MIN_VALUE && snapshot.seekGeneration() != lastSeek))
                titleLayout = null;
            clearAll();
            lastScale = config.textScale;
            lastReveal = config.lyricsReveal;
            lastSeek = snapshot.seekGeneration();
            stageMode = config.lyricsMode;
            resetAnchor();
        }
        if (!show) { if (anyVisible()) clearAll(); return; }
        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || camera.pos == null || camera.orientation == null || camera.projectionMatrix == null) return;
        if (level == null) return;

        Lyrics lyrics = show && snapshot.timing().usable() && snapshot.lyrics().hasLyrics() ? snapshot.lyrics().lyrics() : null;
        long lyricTime = LyricsTimeline.lyricTime(snapshot, config.timingOffsetMs, now);
        wordByWord = config.lyricsReveal == LyricsReveal.WORD_BY_WORD;
        int active = lyrics == null ? -1 : LyricsTimeline.activeLine(lyrics, lyricTime);
        if (config.lyricsMode == LyricsMode.STUDIO && config.lyricsLayout != LyricsLayout.FIXED) {
            if (active >= 0) worldWords.draw(context, camera, minecraft.font, config, lyrics.lines().get(active),
                    active, lyricTime, snapshot.playing());
            return;
        }
        // A solo cue never enters the phrase lanes, whose previews and exits overlap.
        if (config.lyricsReveal == LyricsReveal.SINGLE) {
            if (active >= 0) drawSolo(context, camera, minecraft.font, config, lyrics.lines().get(active),
                    lyricTime, snapshot.playing(), trackSeed, look);
            return;
        }
        if (config.lyricsMode == LyricsMode.STUDIO) {
            if (active >= 0) studio.draw(context,camera,minecraft.font,config,lyrics.lines().get(active),lyricTime,snapshot.playing());
            return;
        }
        if (current != null && active >= 0 && current.index == active && current.line != lyrics.lines().get(active)) clearAll();
        if (current != null && (current.index != active || current.exiting)) { retire(current); current = null; }
        if (active >= 0 && current == null) {
            current = freeSlot();
            current.start(lyrics.lines().get(active), active);
            if (preview.used && preview.index == active) {
                // The preview already sits in this line's lane: keep its words where they are and fade up from it.
                current.placement = preview.placement;
                current.layout = preview.layout;
                current.presence = 1;
                current.carry = preview.level * preview.presence;
                preview.used = false;
            }
        }
        if (lyrics != energyLyrics) {
            energyLyrics = lyrics;
            songRate = LyricsEnergy.songRate(lyrics);
        }
        energy = LyricsEnergy.smooth(energy, LyricsEnergy.target(current == null ? null : current.line, songRate), dt);
        float shownEnergy = config.lyricsReactive ? energy : LyricsEnergy.NEUTRAL;
        if (current != null) current.energy = shownEnergy;
        preview.energy = shownEnergy;

        // A preview would put the whole row on screen before its words are sung.
        int upcoming = lyrics == null || !config.showNextLine || config.lyricsReveal != LyricsReveal.WHOLE_LINE || !snapshot.playing() ? -1 : LyricsTimeline.upcomingLine(lyrics, lyricTime);
        long untilUpcoming = upcoming < 0 ? Long.MAX_VALUE : lyrics.lines().get(upcoming).startMs() - lyricTime;
        long entranceLead = Math.round(LyricsVisibility.ENTRANCE_LEAD_MS / Math.max(0.25f, config.animationSpeed));
        boolean titleCard = show && titleLayout != null && active < 0 && now - titleCardStartNanos < TITLE_CARD_MS * 1_000_000L;
        advance(dt, look, upcoming, untilUpcoming, entranceLead + Math.round(look.dissolveSeconds() * 1000));
        updatePreview(lyrics, upcoming, untilUpcoming, look, entranceLead, titleCard, dt);
        if (!titleCard && !anyVisible()) return;
        if (titleCard && titlePlacement == null) titlePlacement = placementFor(camera, config, look, trackSeed, -1);

        Font font = minecraft.font;
        PoseStack poses = context.poseStack();
        SubmitNodeCollector collector = context.submitNodeCollector();
        float pauseDim = snapshot.playing() ? 1f : 0.6f;
        for (Slot slot : slots) {
            if (!slot.used) continue;
            if (slot.placement == null) slot.placement = placementFor(camera, config, look, trackSeed, slot.index);
            slot.layout = layoutFor(slot, font, config, slot.placement.maxWidth);
            Frame frame = frame(poses, collector, slot.placement, config, look, reduced, pauseDim);
            beginPlacement(poses, slot.placement, camera);
            drawLine(frame, slot, lyricTime, false);
            poses.popPose();
        }
        if (preview.used && preview.line != null && preview.level * preview.presence > 0.02f) {
            if (preview.placement == null) preview.placement = placementFor(camera, config, look, trackSeed, preview.index);
            // Match the active layout now so promotion never re-wraps or relocates the preview's words.
            preview.layout = layoutFor(preview, font, config, preview.placement.maxWidth);
            Frame frame = frame(poses, collector, preview.placement, config, look, reduced, pauseDim);
            beginPlacement(poses, preview.placement, camera);
            drawLine(frame, preview, lyricTime, true);
            poses.popPose();
        }
        if (titleCard) {
            Frame frame = frame(poses, collector, titlePlacement, config, look, reduced, pauseDim);
            beginPlacement(poses, titlePlacement, camera);
            drawTitleCard(frame, font, titlePlacement.maxWidth, now);
            poses.popPose();
        }
    }

    /**
     * The captured view that a stage's lines are composed in. {@code center*} is the stage centre
     * relative to the captured camera position.
     */
    private record Stage(double x, double y, double z, Quaternionf orientation, float pitch, float projectionX, float projectionY,
                         boolean preferSky, double forwardVelocity, float centerX, float centerY, float centerZ, float distance) {}

    private void drawSolo(LevelRenderContext context, CameraRenderState camera, Font font,
                          MusicVisualizerConfig c, LyricLine line, long time, boolean playing,
                          long seed, LyricsPresentation look) {
        SoloTiming.Cue cue = solo.at(line, time);
        if (cue == null) return;
        PoseStack poses = context.poseStack();
        float opacity = playing ? 1f : .76f;
        if (c.lyricsMode == LyricsMode.STUDIO) {
            float depth = 14f, half = depth / safe(camera.projectionMatrix.m11());
            float width = Math.min(1.7f * depth / safe(camera.projectionMatrix.m00()), half * .936f);
            float center = Math.clamp(c.verticalPosition, -.72f, .72f);
            poses.pushPose();
            poses.last().pose().rotate(camera.orientation).translate(0,center*half,-depth);
            solo.draw(poses,context.submitNodeCollector(),font,c,cue,time,opacity,
                    half*.022f*c.textScale,width,half*.48f,1);
        } else {
            if (soloPlacement == null || anchorLine != line) {
                anchorLine = line;
                soloPlacement = placementFor(camera,c,look,seed,-1);
            }
            Placement p = soloPlacement;
            beginPlacement(poses,p,camera);
            solo.draw(poses,context.submitNodeCollector(),font,c,cue,time,opacity*look.opacity(),
                    p.unit*1.72f,p.unit*p.maxWidth,p.unit*p.maxHeight,look.motion());
        }
        poses.popPose();
    }

    private static Stage captureStage(CameraRenderState camera, MusicVisualizerConfig config, LyricsPresentation look, long trackSeed) {
        float projectionY = safe(camera.projectionMatrix.m11());
        float projectionX = safe(camera.projectionMatrix.m00());
        var level = Minecraft.getInstance().level;
        boolean hasSky = level != null && level.dimensionType().hasSkyLight();
        boolean skyAllowed = config.preferSkyLyrics && hasSky && level.canSeeSky(BlockPos.containing(camera.pos));
        // "Only in the sky": compose as if looking up into the sky along the current heading, so every line
        // is placed far out and high above the horizon, never in front of terrain.
        boolean skyOnly = config.lyricsSkyOnly && hasSky;
        float pitch = skyOnly ? SKY_ONLY_PITCH : camera.xRot;
        Quaternionf orientation = skyOnly
                ? new Quaternionf().rotationYXZ((float) Math.PI - camera.yRot * (float) (Math.PI / 180.0),
                        -SKY_ONLY_PITCH * (float) (Math.PI / 180.0), 0f)
                : new Quaternionf(camera.orientation);
        double forward = 0;
        var player = Minecraft.getInstance().player;
        if (player != null) {
            var velocity = player.getDeltaMovement();
            Vector3f ahead = new Vector3f(0, 0, -1).rotate(orientation);
            forward = velocity.x * ahead.x + velocity.y * ahead.y + velocity.z * ahead.z;
        }
        boolean preferSky = skyAllowed || skyOnly;
        LyricsPlacement.Plan center = LyricsPlacement.accountForVelocity(
                LyricsPlacement.choose(look, trackSeed, -1, pitch, projectionY, config.verticalPosition, preferSky), forward);
        float halfHeight = center.distance() / projectionY, halfWidth = center.distance() / projectionX;
        Vector3f offset = new Quaternionf(orientation).transform(
                new Vector3f(center.screenX() * halfWidth, center.screenY() * halfHeight, -center.distance()));
        return new Stage(camera.pos.x, camera.pos.y, camera.pos.z, orientation, pitch, projectionX, projectionY,
                preferSky, forward, offset.x, offset.y, offset.z, center.distance());
    }

    private static boolean stageInView(Stage stage, CameraRenderState camera, LyricsPresentation look) {
        return LyricsPlacement.stageInView((float) (stage.x + stage.centerX - camera.pos.x), (float) (stage.y + stage.centerY - camera.pos.y),
                (float) (stage.z + stage.centerZ - camera.pos.z), camera.orientation, safe(camera.projectionMatrix.m00()),
                safe(camera.projectionMatrix.m11()), stage.distance, look.minStageY());
    }

    /** Places a line in the current stage, starting a fresh stage ahead when the old one has left the view. */
    private Placement placementFor(CameraRenderState camera, MusicVisualizerConfig config, LyricsPresentation look, long trackSeed, int line) {
        if (stage == null || !stageInView(stage, camera, look)) stage = captureStage(camera, config, look, trackSeed);
        Stage s = stage;
        // Word by word, each new line takes the place of the last, which has lifted away: one lane instead of two.
        int lane = config.lyricsReveal == LyricsReveal.WORD_BY_WORD && line >= 0 ? line * 2 : line;
        LyricsPlacement.Plan plan = LyricsPlacement.choose(look, trackSeed, lane, s.pitch, s.projectionY, config.verticalPosition, s.preferSky);
        if (config.lyricsReveal == LyricsReveal.WORD_BY_WORD && line >= 0) plan = LyricsPlacement.wordByWord(plan, s.pitch, s.projectionY);
        plan = LyricsPlacement.fitToView(LyricsPlacement.accountForVelocity(plan, s.forwardVelocity), s.projectionX, s.projectionY);
        float halfHeight = plan.distance() / s.projectionY;
        float halfWidth = plan.distance() / s.projectionX;
        float unit = UNIT_PER_HALF_HEIGHT * halfHeight * config.textScale * plan.visualScale();
        LyricsWorldAnchor anchor = LyricsWorldAnchor.facingViewer(s.x, s.y, s.z, s.orientation,
                plan.screenX() * halfWidth, plan.screenY() * halfHeight, -plan.distance(), plan.yawRadians(), plan.rollRadians());
        return new Placement(anchor, unit, halfWidth, 2 * halfWidth * plan.maxWidthFraction() / unit,
                2 * halfHeight * plan.maxHeightFraction() / unit, plan.distance());
    }

    private record Placement(LyricsWorldAnchor anchor, float unit, float halfWidth, float maxWidth, float maxHeight, float distance) {}

    private static void beginPlacement(PoseStack poses, Placement placement, CameraRenderState camera) {
        poses.pushPose();
        poses.last().pose().mul(placement.anchor.relativeTo(camera.pos.x, camera.pos.y, camera.pos.z));
    }

    private static Frame frame(PoseStack poses, SubmitNodeCollector collector, Placement placement, MusicVisualizerConfig config,
                               LyricsPresentation look, boolean reduced, float pauseDim) {
        return new Frame(poses, collector, placement.unit, placement.halfWidth, placement.maxHeight,
                placement.distance, config, look, reduced, pauseDim);
    }

    /** Groups per-frame constants to keep the drawing helpers' signatures small (one allocation per frame). */
    private record Frame(PoseStack poses, SubmitNodeCollector collector, float unit, float halfWidth, float maxHeight, float distance,
                         MusicVisualizerConfig config, LyricsPresentation look, boolean reduced, float pauseDim) {}

    private void drawLine(Frame frame, Slot slot, long lyricTime, boolean isPreview) {
        LineLayout layout = slot.layout;
        LyricLine line = slot.line;
        List<LyricWord> words = line.words();
        LyricsPresentation look = frame.look;
        // The upcoming line grows to its full size during its entrance, so promotion never changes size.
        float scale = isPreview ? 0.95f + 0.05f * Math.clamp(slot.level / LyricsVisibility.UPCOMING_PEAK, 0f, 1f) : 1;
        LyricsReveal reveal = isPreview ? LyricsReveal.WHOLE_LINE : frame.config.lyricsReveal;
        float extent = 0;
        for (int i = 0; i < layout.width.length; i++) extent = Math.max(extent, Math.abs(layout.centerX[i]) + layout.width[i] * .5f);
        float heightFit = frame.maxHeight / Math.max(1, layout.height);
        float room = Math.min(layout.maxWidth / Math.max(1, extent * 2), heightFit);
        // Quiet passages letter smaller; powerful ones slightly larger, never beyond the line's reserved room.
        float energyScale = frame.reduced ? 1 : LyricsEnergy.scale(slot.energy) * LyricsEnergy.expansion(slot.energy, slot.age);
        float fit = Math.min(Math.min(layout.fit, heightFit) * energyScale, room) * scale;
        float intensity = frame.config.animationIntensity * look.motion();
        float curve = look.curvature() * Math.min(1.5f, frame.config.animationIntensity);
        long stagger = line.wordTimed() ? animator.timedCascadeMs() : animator.untimedStaggerMs();
        for (int i = 0; i < words.size(); i++) {
            if (isPreview) {
                pose.reset();
                pose.y = (float) Math.sin(phase * 1.1 + i * 0.5) * 0.3f * intensity;
            } else {
                LyricWord word = words.get(i);
                if (reveal == LyricsReveal.WORD_BY_WORD && lyricTime < layout.reveal.start(i)) continue;
                float sung = 0;
                if (line.wordTimed()) {
                    long duration = Math.max(1, word.endMs() - word.startMs());
                    sung = Math.clamp((lyricTime - word.startMs()) / (float) duration, 0f, 1f);
                }
                // The whole line fades in at its start; word timing then drives each word's emphasis.
                long revealedFor = reveal == LyricsReveal.WORD_BY_WORD ? lyricTime - layout.reveal.start(i) : lyricTime - line.startMs() - i * stagger;
                animator.word(pose, revealedFor, i, phase, sung, line.wordTimed());
                if (reveal == LyricsReveal.HIGHLIGHT) {
                    float focus = layout.phrasing.emphasis(i,lyricTime);
                    float arrive = LyricsAnimator.easeOutCubic(Math.clamp((lyricTime - line.startMs()) / 155f, 0, 1));
                    pose.alpha = arrive * (lyricTime < layout.reveal.start(i) ? .65f : .91f + .09f*focus);
                    pose.highlight = focus;
                    pose.scale = 1 + .046f*focus*intensity;
                    pose.y = ((1-arrive)*1.6f - focus*.95f)*intensity;
                    pose.z = focus*1.14f*intensity;
                    pose.glow = focus;
                }
                if (reveal == LyricsReveal.WORD_BY_WORD) {
                    // Each new word grows into its place in the row.
                    float grown = LyricsAnimator.easeOutCubic(Math.clamp(revealedFor / WORD_GROW_MS, 0f, 1f));
                    pose.scale *= WORD_START_SCALE + (1f - WORD_START_SCALE) * grown;
                }
                if (slot.exiting && wordByWord) {
                    pose.y -= LyricsAnimator.easeOutCubic(Math.clamp(slot.exitAge / LIFT_SECONDS, 0f, 1f)) * (layout.height + 6f);
                    pose.alpha *= 1f - LyricsAnimator.smooth((slot.exitAge - FADE_DELAY_SECONDS) / FADE_SECONDS);
                    pose.glow = 0;
                } else if (slot.exiting) {
                    pose.highlight *= slot.level;
                    pose.glow *= slot.level;
                    if (slot.dissolving) animator.exit(pose, slot.exit, i);
                }
                pose.alpha = Math.max(pose.alpha, slot.carry);
            }
            if (frame.reduced) LyricsAnimator.reduceMotion(pose);
            float alpha = pose.alpha * slot.presence * slot.level * look.opacity() * frame.config.opacity * frame.pauseDim;
            if (alpha < 0.02f) continue;

            // Gentle cylindrical curvature plus a static per-word depth: words occupy slightly different
            // distances, so moving around them shifts the perspective like real objects.
            float worldX = layout.centerX[i] * fit * frame.unit;
            float normalizedX = Math.clamp(worldX / Math.max(0.01f, frame.halfWidth), -1f, 1f);
            float curveZ = -normalizedX * normalizedX * 16f * curve;
            float yaw = -normalizedX * 0.2f * curve;

            // Depth offsets must not slide words across the screen under perspective (neighbours would
            // overlap): scale the whole in-plane position so each word keeps its layout spot while changing size.
            float depth = pose.z + curveZ + LyricsPlacement.wordDepth(slot.index, i) * look.wordDepth();
            float keep = (frame.distance - depth * frame.unit) / frame.distance;
            PoseStack poses = frame.poses;
            poses.pushPose();
            Matrix4f matrix = poses.last().pose();
            matrix.scale(frame.unit, -frame.unit, frame.unit);
            matrix.translate((layout.centerX[i] * fit + pose.x) * keep, (layout.rowY[i] * fit + pose.y) * keep, depth);
            matrix.rotateY(yaw);
            matrix.rotateZ((float) Math.toRadians(pose.rotation));
            float wordScale = pose.scale * fit;
            matrix.scale(wordScale, wordScale, wordScale);
            submitWord(frame, layout, i, alpha, pose.highlight, isPreview ? 0 : pose.glow, isPreview ? 0 : pose.split, isPreview ? 0 : pose.extrusion);
            poses.popPose();
        }
    }

    private static void submitWord(Frame frame, LineLayout layout, int i, float alpha, float highlight, float glow, float split, float extrusion) {
        MusicVisualizerConfig config = frame.config;
        float x = -layout.width[i] / 2f, y = layout.textOffsetY;
        if (extrusion > .02f) {
            int side = mix(config.accentRgb(), 0x090D22, .62f);
            for (int k = 3; k > 0; k--) submitLayer(frame, layout, i, x + k * .13f, y + k * .17f,
                    -k * extrusion, argb(alpha * .82f, side));
        }
        if (split > .01f) {
            submitLayer(frame, layout, i, x - split, y, -.4f, argb(alpha * .65f, 0x71F4FF));
            submitLayer(frame, layout, i, x + split, y, -.2f, argb(alpha * .65f, 0xC9A1FF));
        }
        // A soft drop shadow keeps letters legible against bright sky without a heavy bloom. Layers are
        // separated physically so distance sorting keeps the core in front from every angle.
        submitLayer(frame, layout, i, x + 0.55f, y + 0.6f, -0.6f, argb(alpha * 0.45f, SHADOW));
        int lavender = mix(LAVENDER, config.accentRgb(), 0.78f);
        if (config.glow && alpha * glow * frame.look.glow() > .55f) {
            // A faint lavender halo only around the brightest (sung) words.
            int halo = argb(alpha * glow * frame.look.glow() * 0.18f, lavender);
            for (int k = 0; k < HALO_OFFSETS.length; k += 2)
                submitLayer(frame, layout, i, x + HALO_OFFSETS[k], y + HALO_OFFSETS[k + 1], -0.3f, halo);
        }
        int color = argb(alpha, mix(config.textRgb(), config.accentRgb(), .96f * highlight));
        submitLayer(frame, layout, i, x, y, 0.5f, color);
    }

    private static void submitLayer(Frame frame, LineLayout layout, int i, float x, float y, float depth, int color) {
        // The text shader discards alpha below 0.1. Never submit invisible fringe/fade geometry.
        if ((color >>> 24) < 26) return;
        frame.poses.pushPose();
        frame.poses.last().pose().translate(0, 0, depth);
        submit(frame, layout, i, x, y, color, false);
        frame.poses.popPose();
    }

    private static void submit(Frame frame, LineLayout layout, int i, float x, float y, int color, boolean shadow) {
        frame.collector.submitText(frame.poses, x, y, layout.text[i], shadow, Font.DisplayMode.SEE_THROUGH, LightCoordsUtil.FULL_BRIGHT, color, 0, 0);
    }

    /** "Now playing" card shown on song changes while no lyric line is up. */
    private void drawTitleCard(Frame frame, Font font, float maxWidth, long now) {
        float t = (now - titleCardStartNanos) / 1_000_000f;
        float in = LyricsAnimator.easeOutCubic(Math.min(1f, t / 600f));
        float out = 1 - LyricsAnimator.easeInCubic(Math.clamp((t - (TITLE_CARD_MS - 900)) / 900f, 0f, 1f));
        float alpha = in * out * frame.config.opacity * frame.look.opacity() * 0.9f;
        if (alpha < 0.02f) return;
        if (!titleLayout.matches(titleLayout.line, frame.config.fontStyle, maxWidth)) {
            titleLayout = new LineLayout(titleLayout.line, font, frame.config.fontStyle, maxWidth);
            if (artistLayout != null) artistLayout = new LineLayout(artistLayout.line, font, frame.config.fontStyle, maxWidth / 0.7f);
        }
        float motion = frame.reduced ? 0 : frame.config.animationIntensity * frame.look.motion();
        float rise = (1 - in) * 4f * motion;
        float depth = (1 - in) * -12f * motion;
        drawStatic(frame, titleLayout, alpha, 1f, -5f + rise, 0, depth);
        if (artistLayout != null) drawStatic(frame, artistLayout, alpha * 0.85f, 0.7f, 8f + rise, 1f, depth);
    }

    private static void drawStatic(Frame frame, LineLayout layout, float alpha, float scale, float y, float highlight, float z) {
        float fit = Math.min(layout.fit, frame.maxHeight / Math.max(1, layout.height)) * scale;
        for (int i = 0; i < layout.text.length; i++) {
            PoseStack poses = frame.poses;
            poses.pushPose();
            Matrix4f matrix = poses.last().pose();
            matrix.scale(frame.unit, -frame.unit, frame.unit);
            matrix.translate(layout.centerX[i] * fit, layout.rowY[i] * fit + y, z);
            matrix.scale(fit, fit, fit);
            submitWord(frame, layout, i, alpha, highlight, 0.6f, 0, 0);
            poses.popPose();
        }
    }

    private void prepareTitleCard(PlaybackSnapshot snapshot, long now) {
        titleLayout = null;
        artistLayout = null;
        if (!snapshot.hasTrack()) return;
        Font font = Minecraft.getInstance().font;
        titleLayout = new LineLayout(untimedLine(snapshot.track().title()), font, LyricsFontStyle.BOLD, 1);
        if (!snapshot.track().artist().isEmpty())
            artistLayout = new LineLayout(untimedLine(snapshot.track().artist()), font, LyricsFontStyle.REGULAR, 1);
        titleCardStartNanos = now;
    }

    private static LyricLine untimedLine(String text) {
        List<LyricWord> words = new ArrayList<>();
        for (String token : text.strip().split("\\s+")) if (!token.isEmpty()) words.add(new LyricWord(token, -1, -1, false));
        return new LyricLine(0, -1, text, words, false);
    }

    private LineLayout layoutFor(Slot slot, Font font, MusicVisualizerConfig config, float maxWidth) {
        LineLayout layout = slot.layout;
        return layout != null && layout.matches(slot.line, config.fontStyle, maxWidth) ? layout : new LineLayout(slot.line, font, config.fontStyle, maxWidth);
    }

    /** The upcoming line rests almost invisible, enters shortly before it is sung and waits for its lane to clear. */
    private void updatePreview(Lyrics lyrics, int upcoming, long untilUpcoming, LyricsPresentation look, long entranceLead,
                               boolean titleCard, float dt) {
        float speed = 1000f / animator.lineTransitionMs();
        if (upcoming >= 0 && (current == null || upcoming != current.index)) {
            if (!preview.used || preview.index != upcoming) preview.start(lyrics.lines().get(upcoming), upcoming);
            preview.presence = Math.min(1, preview.presence + dt * speed * 0.6f);
            preview.level = titleCard ? 0
                    : LyricsVisibility.upcoming(untilUpcoming, look.upcomingFloor(), entranceLead) * (1 - laneOccupancy(upcoming));
        } else if (preview.used) {
            preview.presence = Math.max(0, preview.presence - dt * speed * 2);
            if (preview.presence == 0) preview.used = false;
        }
    }

    /** 1 while a held previous line fills this line's lane, falling to 0 as it dissolves. */
    private float laneOccupancy(int index) {
        float occupied = 0;
        for (Slot slot : slots)
            if (slot.used && slot.exiting && Math.floorMod(slot.index, 2) == Math.floorMod(index, 2)) occupied = Math.max(occupied, 1 - slot.exit);
        return occupied;
    }

    /** Only the most recent previous line is held; older ones dissolve. */
    private boolean wordByWord;

    private void retire(Slot slot) {
        for (Slot other : slots) if (other.used && other.exiting) other.dissolving = true;
        slot.exiting = true;
        slot.exitAge = 0;
        slot.carry = 0;
    }

    private void advance(float dt, LyricsPresentation look, int upcoming, long untilUpcoming, long laneLeadMs) {
        float speed = 1000f / animator.lineTransitionMs();
        for (Slot slot : slots) {
            if (!slot.used) continue;
            if (slot.exiting && wordByWord) {
                slot.exitAge += dt;
                slot.level = 1;
                if (slot.exitAge >= FADE_DELAY_SECONDS + FADE_SECONDS) { slot.used = false; slot.layout = null; slot.placement = null; }
            } else if (slot.exiting) {
                slot.exitAge += dt;
                slot.level = LyricsVisibility.previous(slot.exitAge);
                boolean laneNeeded = upcoming >= 0 && Math.floorMod(slot.index, 2) == Math.floorMod(upcoming, 2) && untilUpcoming < laneLeadMs;
                if (!slot.dissolving && LyricsVisibility.shouldDissolve(slot.exitAge, current != null, laneNeeded)) slot.dissolving = true;
                if (slot.dissolving) {
                    slot.exit = Math.min(1, slot.exit + dt / look.dissolveSeconds());
                    if (slot.exit >= 1) { slot.used = false; slot.layout = null; slot.placement = null; }
                }
            } else {
                slot.age += dt;
                // Song-time reveals handle normal playback; presence crossfades lines entered mid-way (seeks, resumes).
                slot.presence = Math.min(1, slot.presence + dt * speed * (animator.style() == LyricsAnimationStyle.CINEMATIC ? 1.2f : 2.5f));
                // The preview's visibility hands over across about half a word entrance, so promotion never dips.
                slot.carry = Math.max(0, slot.carry - dt * 600f / animator.entranceMs());
            }
        }
    }

    private Slot freeSlot() {
        Slot oldest = null;
        for (Slot slot : slots) {
            if (!slot.used) return slot;
            if (slot.exiting && (oldest == null || slot.exit > oldest.exit)) oldest = slot;
        }
        return oldest != null ? oldest : slots[0];
    }

    private void clearAll() {
        worldWords.clear();
        soloPlacement = null;
        anchorLine = null;
        for (Slot slot : slots) {
            slot.used = false;
            slot.layout = null;
            slot.placement = null;
        }
        current = null;
        preview.used = false;
        preview.placement = null;
    }

    private boolean anyVisible() {
        if (preview.used) return true;
        for (Slot slot : slots) if (slot.used) return true;
        return false;
    }

    private static float safe(float value) { return !Float.isFinite(value) || Math.abs(value) < 1e-3f ? 1.43f : Math.abs(value); }

    static int argb(float alpha, int rgb) { return Math.round(Math.clamp(alpha, 0f, 1f) * 255) << 24 | (rgb & 0xFFFFFF); }

    static int mix(int a, int b, float t) {
        t = Math.clamp(t, 0f, 1f);
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return r << 16 | g << 8 | bl;
    }
}
