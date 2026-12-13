package dev.felle.visuals.musicsmoke;

import com.mojang.blaze3d.platform.InputConstants;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkyQuality;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.music.MusicVisualizerClient;
import dev.felle.visuals.music.config.LyricsAnimationStyle;
import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LrcParser;
import dev.felle.visuals.music.lyrics.Lyrics;
import dev.felle.visuals.music.lyrics.LyricsResult;
import dev.felle.visuals.music.media.MediaSourceKind;
import dev.felle.visuals.music.media.PlaybackStatus;
import dev.felle.visuals.music.playback.MusicTrack;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.playback.TimingSource;
import dev.felle.visuals.music.render.Lyrics3DRenderer;
import dev.felle.visuals.music.render.MusicHudRenderer;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development-only in-world test of the real world-space lyric and HUD renderers, driven by scripted playback
 * (original demo lyrics, no network) so every preset can be captured deterministically. Also records
 * what the live detection pipeline reports. Runs only with -Dfellesvisuals.musicSmoke=true.
 */
public final class MusicSmokeClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("FellesVisualsMusicSmoke");
    private static final String DEMO_LRC = """
            [00:00.40]<00:00.40>Light <00:00.80>runs <00:01.10>through <00:01.50>the <00:01.70>hollow <00:02.30>sky<00:03.20>
            [00:03.40]Every block a beating drum
            [00:06.80]We build the dawn from scattered stone
            [00:10.50]And carry starlight home
            [00:14.00]
            """;
    private record Shot(String name, LyricsAnimationStyle style, long lyricTimeAtCapture, boolean lyrics,
                        boolean paused, int worldPose, boolean skyPreference, boolean elevatedCamera) {}
    private record CameraPose(double x, double y, double z) {}
    private static final Shot[] SHOTS = {
            new Shot("kinetic-wordsync", LyricsAnimationStyle.KINETIC, 1_950, true, false, 0, true, false),
            new Shot("float", LyricsAnimationStyle.FLOAT, 3_850, true, false, 0, true, false),
            new Shot("cinematic", LyricsAnimationStyle.CINEMATIC, 7_700, true, false, 0, true, false),
            new Shot("title-card", LyricsAnimationStyle.KINETIC, 20_000, false, false, 0, true, false),
            new Shot("paused", LyricsAnimationStyle.KINETIC, 1_950, true, true, 0, true, false),
            new Shot("world-anchor-baseline", LyricsAnimationStyle.KINETIC, 1_950, true, false, 1, false, false),
            new Shot("world-anchor-rotated", LyricsAnimationStyle.KINETIC, 1_950, true, false, 2, false, false),
            new Shot("world-anchor-translated", LyricsAnimationStyle.KINETIC, 1_950, true, false, 3, false, false),
            new Shot("sky-placement", LyricsAnimationStyle.KINETIC, 1_950, true, false, 0, true, true),
            new Shot("close-placement", LyricsAnimationStyle.KINETIC, 1_950, true, false, 0, false, true),
    };
    private static final int SETTLE_TICKS = 24;

    private final String runId = Long.toString(System.currentTimeMillis());
    private final StringBuilder report = new StringBuilder("FellesVisuals music visualizer smoke test\n");
    private final Lyrics3DRenderer lyricsRenderer = new Lyrics3DRenderer();
    private final MusicHudRenderer hudRenderer = new MusicHudRenderer();
    private final MusicVisualizerConfig config = new MusicVisualizerConfig();
    private volatile PlaybackSnapshot snapshot;
    private long renderNanos, renderFrames;
    private int ticks, wait, shot, captured;
    private boolean created, positioned, screenshotPending, finished, menuKeySent, restored;
    private boolean previousPauseOnLostFocus;
    private int previousRenderDistance, previousFramerateLimit, previousGuiScale;
    private MusicVisualizerConfig previousMusicConfig;
    private SkySettings previousSkySettings;
    private PlaybackSnapshot anchorSnapshot;
    private double anchorX, anchorY, anchorZ, expectedX, expectedY, expectedZ;
    private float anchorYaw, anchorPitch, expectedYaw;
    private double lastPoseX, lastPoseY, lastPoseZ;
    private boolean hasPoseSample;
    private int stablePoseTicks, poseChecks;
    private float controlledYaw = 25, controlledPitch = 4;
    private boolean previousMouseGrabbed, mouseStateCaptured;
    private volatile CameraPose initialServerPose;
    private CameraPose skyComparisonPose;
    private boolean initialPlacementReady, pendingSnapshot;
    private int initialPoseChecks;

    @Override public void onInitializeClient() {
        if (!Boolean.getBoolean("fellesvisuals.musicSmoke")) return;
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            PlaybackSnapshot current = snapshot;
            if (current == null || finished) return;
            try {
                long start = System.nanoTime();
                lyricsRenderer.render(context, current, config);
                renderNanos += System.nanoTime() - start;
                renderFrames++;
            } catch (RuntimeException | LinkageError error) {
                fail(Minecraft.getInstance(), "World rendering failed", error);
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("fellesvisuals_music_smoke", "hud"),
                (graphics, delta) -> {
                    if (snapshot == null || finished) return;
                    try { hudRenderer.render(graphics, snapshot, null, config); }
                    catch (RuntimeException | LinkageError error) { fail(Minecraft.getInstance(), "HUD rendering failed", error); }
                });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (finished) return;
            try { tick(client); }
            catch (Exception error) { fail(client, "Unhandled smoke test error", error); }
        });
    }

    private void tick(Minecraft client) throws Exception {
        if (++ticks > 12000) { fail(client, "Timed out", null); return; }
        if (!created) {
            if (!(client.gui.screen() instanceof dev.felle.visuals.menu.FellesTitleScreen) || client.gui.overlay() != null) return;
            created = true;
            previousPauseOnLostFocus = client.options.pauseOnLostFocus;
            previousRenderDistance = client.options.renderDistance().get();
            previousFramerateLimit = client.options.framerateLimit().get();
            previousGuiScale = client.options.guiScale().get();
            previousMusicConfig = MusicVisualizerClient.config().copy();
            previousSkySettings = new SkySettings();
            copySkySettings(FellesVisualsClient.settings(), previousSkySettings);
            SkySettings sky = FellesVisualsClient.settings();
            sky.enabled = true;
            sky.style = SkyStyle.COSMIC;
            sky.quality = SkyQuality.REAL;
            sky.brightness = 1f;
            sky.fixedTime = true;
            sky.cloudsEnabled = false;
            sky.animationSpeed = 0f;
            report.append("QA sky: COSMIC / REAL / fixedTime=true / clouds=false / animationSpeed=0 (memory only)\n");
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(8);
            client.options.framerateLimit().set(260);
            client.options.guiScale().set(2);
            var settings = new LevelSettings("FellesVisuals Music QA " + runId, GameType.CREATIVE,
                    new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
            client.createWorldOpenFlows().createFreshLevel("FellesVisuals-Music-QA-" + runId, settings,
                    new WorldOptions(723155283L, false, false), WorldPresets::createNormalWorldDimensions, client.gui.screen());
            wait = 240;
            return;
        }
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        KeyMapping.releaseAll();
        if (positioned) {
            keepClientFlying(client);
            if (shot < SHOTS.length) {
                // QA owns this development camera. Do not let physical pointer movement change a comparison pose.
                if (client.mouseHandler.isMouseGrabbed()) client.mouseHandler.releaseMouse();
                client.player.setYRot(controlledYaw);
                client.player.setXRot(controlledPitch);
            }
            if (hasPoseSample && Math.abs(client.player.getX() - lastPoseX) < 0.0001
                    && Math.abs(client.player.getY() - lastPoseY) < 0.0001 && Math.abs(client.player.getZ() - lastPoseZ) < 0.0001)
                stablePoseTicks++;
            else stablePoseTicks = 0;
            lastPoseX = client.player.getX();
            lastPoseY = client.player.getY();
            lastPoseZ = client.player.getZ();
            hasPoseSample = true;
        }
        if (wait-- > 0 || screenshotPending) return;
        if (!positioned) {
            positioned = true;
            client.gui.setScreen(null);
            previousMouseGrabbed = client.mouseHandler.isMouseGrabbed();
            mouseStateCaptured = true;
            client.mouseHandler.releaseMouse();
            client.player.setYRot(controlledYaw);
            client.player.setXRot(controlledPitch);
            keepClientFlying(client);
            var server = client.getSingleplayerServer();
            var id = client.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) return;
                var level = server.overworld();
                int x = player.blockPosition().getX(), z = player.blockPosition().getZ();
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 6;
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.setDeltaMovement(0, 0, 0);
                player.onUpdateAbilities();
                player.teleportTo(level, x + 0.5, y, z + 0.5, Set.of(), 25, 4, true);
                initialServerPose = new CameraPose(x + 0.5, y, z + 0.5);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set 6000");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time pause");
            });
            wait = SETTLE_TICKS;
            return;
        }
        if (!initialPlacementReady) {
            CameraPose target = initialServerPose;
            if (target == null || Math.abs(client.player.getX() - target.x) > 0.05
                    || Math.abs(client.player.getY() - target.y) > 0.05 || Math.abs(client.player.getZ() - target.z) > 0.05
                    || stablePoseTicks < 6) {
                if (++initialPoseChecks > 200) throw new IllegalStateException("Initial server teleport did not settle: actual="
                        + client.player.position() + ", expected=" + target + ", stableTicks=" + stablePoseTicks);
                return;
            }
            initialPlacementReady = true;
            report.append(String.format(Locale.ROOT, "Initial teleport settled before publishing lyrics: x=%.3f y=%.3f z=%.3f%n",
                    client.player.getX(), client.player.getY(), client.player.getZ()));
            PlaybackSnapshot live = MusicVisualizerClient.snapshot();
            report.append("Live detection status in-game: ").append(live.sourceStatus())
                    .append(live.hasTrack() ? " | track: " + live.track().title() : "")
                    .append(live.detectedSources().isEmpty() ? "" : " | detected: " + live.detectedSources()).append('\n');
            // Use one scripted presentation, even when an actual media app is playing during QA.
            MusicVisualizerConfig production = MusicVisualizerClient.config();
            production.showLyrics = false;
            production.showHud = false;
            prepareShot(client);
            return;
        }
        if (pendingSnapshot) {
            if (stablePoseTicks < 6) {
                if (++poseChecks > 40) throw new IllegalStateException("Camera did not settle before publishing a new lyric anchor");
                return;
            }
            publishSnapshot();
            pendingSnapshot = false;
            wait = SETTLE_TICKS;
            return;
        }
        if (shot < SHOTS.length) {
            capture(client, "fellesvisuals-music-" + runId + "-" + SHOTS[shot].name + ".png");
        } else if (shot == SHOTS.length) {
            snapshot = null;
            if (!menuKeySent) {
                MusicVisualizerClient.config().copyFrom(new MusicVisualizerConfig());
                menuKeySent = true;
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, "music"));
                wait = 30;
                return;
            }
            if (!(client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen)) {
                fail(client, "Music hub page did not open", null);
                return;
            }
            report.append("PASS: Music hub page opened\n");
            capture(client, "fellesvisuals-music-" + runId + "-settings.png");
        } else {
            client.gui.setScreen(null);
            restore(client);
            report.append(String.format(Locale.ROOT, "World-space lyrics: %d frames, average %.1f us per frame (CPU, submit phase)%n",
                    renderFrames, renderFrames == 0 ? 0 : renderNanos / 1000.0 / renderFrames));
            report.append("PASS: ").append(captured).append(" screenshots saved\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-music-smoke-" + runId + ".txt"), report);
            LOG.info("MUSIC SMOKE PASS:\n{}", report);
            finished = true;
            client.stop();
        }
    }

    /** All world-anchor poses share the exact immutable snapshot, keeping line and anchor generation unchanged. */
    private void prepareShot(Minecraft client) {
        Shot next = SHOTS[shot];
        stablePoseTicks = poseChecks = 0;
        if (next.worldPose > 1) {
            if (snapshot != anchorSnapshot) throw new IllegalStateException("World-anchor comparison changed the playback snapshot");
            teleportAnchorCamera(client, next.worldPose == 3 ? anchorX + 2 : anchorX,
                    anchorY, anchorZ, next.worldPose == 2 ? anchorYaw + 25 : anchorYaw);
            wait = SETTLE_TICKS;
            return;
        }
        config.copyFrom(new MusicVisualizerConfig());
        config.enabled = true;
        config.showLyrics = true;
        config.showHud = true;
        config.animationStyle = next.style;
        config.preferSkyLyrics = next.skyPreference;
        controlledYaw = 25;
        controlledPitch = next.elevatedCamera ? -35 : 4;
        snapshot = null;
        pendingSnapshot = true;
        wait = 6;
    }

    private void publishSnapshot() {
        Shot next = SHOTS[shot];
        Lyrics lyrics = LrcParser.parse(DEMO_LRC);
        MusicTrack track = new MusicTrack("smoke", MediaSourceKind.OTHER, "Smoke test", "Hollow Sky", "FellesVisuals QA", "Demo", 60_000);
        LyricsResult result = next.lyrics ? new LyricsResult(LyricsResult.Status.SYNCED, lyrics, "Demo lyrics")
                : LyricsResult.of(LyricsResult.Status.NOT_FOUND, "No synced lyrics found");
        snapshot = new PlaybackSnapshot(track, next.paused ? PlaybackStatus.PAUSED : PlaybackStatus.PLAYING,
                next.lyricTimeAtCapture, System.nanoTime(), 0, TimingSource.REPORTED,
                shot + 1, 0, result, next.paused ? "Smoke test · paused" : "Smoke test · playing", "");
        if (next.worldPose == 1) {
            anchorSnapshot = snapshot;
        }
    }

    private void teleportAnchorCamera(Minecraft client, double x, double y, double z, float yaw) {
        expectedX = x;
        expectedY = y;
        expectedZ = z;
        expectedYaw = yaw;
        controlledYaw = yaw;
        controlledPitch = anchorPitch;
        var server = client.getSingleplayerServer();
        var id = client.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.setDeltaMovement(0, 0, 0);
                player.onUpdateAbilities();
                player.teleportTo(server.overworld(), x, y, z, Set.of(), yaw, anchorPitch, true);
            }
        });
    }

    private static void keepClientFlying(Minecraft client) {
        boolean changed = !client.player.getAbilities().mayfly || !client.player.getAbilities().flying;
        client.player.getAbilities().mayfly = true;
        client.player.getAbilities().flying = true;
        client.player.setDeltaMovement(0, 0, 0);
        if (changed) client.player.onUpdateAbilities();
    }

    private void capture(Minecraft client, String filename) {
        if (shot < SHOTS.length && SHOTS[shot].elevatedCamera) {
            if (Math.abs(client.player.getYRot() - 25) > 0.5 || Math.abs(client.player.getXRot() + 35) > 0.5)
                throw new IllegalStateException("Sky/close comparison camera angle changed");
            if (SHOTS[shot].skyPreference) {
                skyComparisonPose = new CameraPose(client.player.getX(), client.player.getY(), client.player.getZ());
            } else if (skyComparisonPose == null || Math.abs(client.player.getX() - skyComparisonPose.x) > 0.05
                    || Math.abs(client.player.getY() - skyComparisonPose.y) > 0.05 || Math.abs(client.player.getZ() - skyComparisonPose.z) > 0.05) {
                throw new IllegalStateException("Sky/close comparison camera position changed: actual="
                        + client.player.position() + ", expected=" + skyComparisonPose);
            }
            report.append(String.format(Locale.ROOT, "Placement comparison: preferSkyLyrics=%s; x=%.3f y=%.3f z=%.3f yaw=%.1f pitch=%.1f%n",
                    config.preferSkyLyrics, client.player.getX(), client.player.getY(), client.player.getZ(),
                    client.player.getYRot(), client.player.getXRot()));
        }
        if (shot < SHOTS.length && SHOTS[shot].worldPose > 0) {
            if (snapshot != anchorSnapshot) throw new IllegalStateException("World-anchor capture lost its original snapshot");
            boolean baseline = SHOTS[shot].worldPose == 1;
            boolean reached = baseline || Math.abs(client.player.getX() - expectedX) <= 0.05
                    && Math.abs(client.player.getY() - expectedY) <= 0.05 && Math.abs(client.player.getZ() - expectedZ) <= 0.05
                    && Math.abs(client.player.getYRot() - expectedYaw) <= 0.5;
            if (stablePoseTicks < 6 || !reached) {
                if (++poseChecks > 40) throw new IllegalStateException(String.format(Locale.ROOT,
                        "World-anchor camera unstable or not at requested pose: actual=(%.5f,%.5f,%.5f yaw %.2f), expected=(%.5f,%.5f,%.5f yaw %.2f), stableTicks=%d",
                        client.player.getX(), client.player.getY(), client.player.getZ(), client.player.getYRot(),
                        expectedX, expectedY, expectedZ, expectedYaw, stablePoseTicks));
                wait = 1;
                return;
            }
            if (baseline) {
                // Read the baseline after its settling period; it is the actual origin of both later teleports.
                anchorX = expectedX = client.player.getX();
                anchorY = expectedY = client.player.getY();
                anchorZ = expectedZ = client.player.getZ();
                anchorYaw = expectedYaw = client.player.getYRot();
                anchorPitch = client.player.getXRot();
            }
            report.append(String.format(Locale.ROOT, "World-anchor pose %d: x=%.3f y=%.3f z=%.3f yaw=%.1f; shared generation=%d%n",
                    SHOTS[shot].worldPose, client.player.getX(), client.player.getY(), client.player.getZ(),
                    client.player.getYRot(), snapshot.trackGeneration()));
        }
        screenshotPending = true;
        int fps = client.getFps();
        long position = snapshot == null ? -1 : snapshot.positionAt(System.nanoTime());
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            try {
                var file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
                if (!Files.isRegularFile(file) || Files.size(file) == 0) { fail(client, "Screenshot failed: " + message.getString(), null); return; }
                report.append(filename).append("; FPS=").append(fps).append("; lyricTime=").append(position).append("ms");
                if (shot < SHOTS.length) report.append("; paused=").append(SHOTS[shot].paused)
                        .append("; preferSkyLyrics=").append(config.preferSkyLyrics)
                        .append("; cameraPitch=").append(controlledPitch)
                        .append("; generation=").append(snapshot.trackGeneration());
                report.append('\n');
                captured++;
                shot++;
                screenshotPending = false;
                if (shot < SHOTS.length) prepareShot(client);
                else wait = 20;
            } catch (Exception error) { fail(client, "Could not verify screenshot", error); }
        }));
    }

    private void fail(Minecraft client, String reason, Throwable error) {
        if (finished) return;
        finished = true;
        snapshot = null;
        LOG.error("MUSIC SMOKE FAIL: " + reason, error);
        try {
            client.gui.setScreen(null);
            restore(client);
        } catch (RuntimeException restoreError) { LOG.error("Could not restore smoke test settings", restoreError); }
        try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-music-smoke-" + runId + ".txt"),
                report + "FAIL: " + reason + (error == null ? "" : " | " + error.getMessage()) + "\n"); }
        catch (Exception writeError) { LOG.error("Could not save failure report", writeError); }
        client.stop();
    }

    private void restore(Minecraft client) {
        if (restored || !created) return;
        restored = true;
        if (previousMusicConfig != null) {
            MusicVisualizerClient.config().copyFrom(previousMusicConfig);
            MusicVisualizerClient.applyConfig();
            MusicVisualizerClient.saveConfig();
        }
        if (previousSkySettings != null) copySkySettings(previousSkySettings, FellesVisualsClient.settings());
        client.options.pauseOnLostFocus = previousPauseOnLostFocus;
        client.options.renderDistance().set(previousRenderDistance);
        client.options.framerateLimit().set(previousFramerateLimit);
        client.options.guiScale().set(previousGuiScale);
        client.options.save();
        if (mouseStateCaptured) {
            if (previousMouseGrabbed) client.mouseHandler.grabMouse();
            else client.mouseHandler.releaseMouse();
        }
    }

    /** Explicitly covers every current sky field; QA never persists the presentation override. */
    private static void copySkySettings(SkySettings source, SkySettings target) {
        target.enabled = source.enabled;
        target.style = source.style;
        target.quality = source.quality;
        target.brightness = source.brightness;
        target.cloudsEnabled = source.cloudsEnabled;
        target.cloudCoverage = source.cloudCoverage;
        target.animationSpeed = source.animationSpeed;
        target.skyResolutionScale = source.skyResolutionScale;
        target.showMoon = source.showMoon;
        target.fixedTime = source.fixedTime;
    }
}
