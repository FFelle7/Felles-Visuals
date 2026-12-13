package dev.felle.visuals.smoke;

import com.mojang.blaze3d.platform.NativeImage;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkyQuality;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import dev.felle.visuals.theme.AtmosphereThemes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Development source set only. Runs only with -Dfellesvisuals.smoke=true. */
public final class SkySmokeClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("FellesVisualsSmoke");
    private static final String[] EXTRA_SHOTS = {
        "real-cosmic-clouds-off", "real-aurora-clouds-off", "real-moon-zenith", "real-cosmic-horizon",
        "real-clouds-on", "real-clouds-off", "real-bob-rest", "real-bob-max", "real-galaxy-clouds-off",
        "real-always-night-noon", "real-moon-off", "resolution-native", "resolution-2x", "resolution-4x",
        "storm-noon", "storm-night-strike", "real-galaxy-hole", "real-nebula", "real-caustics", "real-aurora-violet",
        "world-rain-puddles", "world-snow-wind", "world-iron-arena", "world-iron-arena-rain", "world-cloud-mirror-rain", "world-cloud-mirror-close", "world-glass-mirror", "world-glass-close", "world-sakura-petals", "world-sakura-motion", "world-selected-stone", "world-all-blocks", "world-petals-off", "world-sakura-sky-clouds-on", "world-sakura-sky-clouds-off", "world-aurora-sky-reflected", "world-arena-flight-high", "world-arena-flight-distant", "world-sakura-matching-sky", "world-origin-covered", "world-sakura-petals-maximum", "world-dark-water-clear", "world-dark-water-motion", "world-reflection-ultra", "world-reflection-bob"
    };
    private static final int STYLES_FIRST_SHOT = 22, WORLD_FIRST_SHOT = 26;
    private static final int RESOLUTION_FIRST_SHOT = 17, STORM_FIRST_SHOT = 20;
    private static final String[] HUB_PAGES = {"home", "sky", "weather", "music"};
    private int extraStage, extraStep;
    private boolean strikeTriggered;
    private int interactionStep;
    private int arenaUiStep;
    private int arenaFixtureWait;
    private AtmosphereThemes.Config arenaSavedTheme;
    private dev.felle.visuals.pvp.GroundWaterSmoke groundWater;

    /** Clicks through the real hub with synthetic mouse events, as the player would. */
    private void interactWithHub(Minecraft client) {
        if (interactionStep == 0) {
            client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, "home"));
            interactionStep = 1;
            wait = 30;
            return;
        }
        if (!(client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen hub)) {
            fail(client, "Hub closed during interaction test", null);
            return;
        }
        String before = hub.currentPageId();
        boolean enabledBefore = FellesVisualsClient.settings().enabled;
        String target = switch (interactionStep) { case 1 -> "card:0"; case 2 -> "master"; case 3 -> "master"; case 4 -> "nav:2"; default -> "nav:0"; };
        double[] point = hub.pointFor(target);
        // Real input path: the same MouseHandler callbacks the OS window drives, in window pixels.
        var window = client.getWindow();
        double scale = window.getGuiScale();
        var button = new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0);
        client.mouseHandler.onMove(window.handle(), point[0] * scale, point[1] * scale, 0, 0);
        client.mouseHandler.onButton(window.handle(), button, 1);
        client.mouseHandler.onButton(window.handle(), button, 0);
        boolean handled = true;
        report.append(String.format(Locale.ROOT, "Hub click %s at (%.0f, %.0f): handled=%s page %s -> %s, sky enabled %s -> %s%n",
            target, point[0], point[1], handled, before, hub.currentPageId(), enabledBefore, FellesVisualsClient.settings().enabled));
        boolean ok = switch (interactionStep) {
            case 1 -> hub.currentPageId().equals("sky");
            case 2, 3 -> FellesVisualsClient.settings().enabled != enabledBefore;
            case 4 -> hub.currentPageId().equals("weather");
            default -> hub.currentPageId().equals("home");
        };
        if (!ok) { fail(client, "Hub click on " + target + " had no effect", null); return; }
        interactionStep++;
        wait = 10;
    }
    private String hubPageShown;
    private static final long SAMPLE_DURATION_NANOS = 3_000_000_000L;
    private static final int SKY_SHOTS = 6 + EXTRA_SHOTS.length;
    private static volatile boolean bobOverride;
    private static volatile boolean maximumBob;
    private static volatile SkySmokeClient activeInstance;
    private final String runId = Long.toString(System.currentTimeMillis());
    private final StringBuilder report = new StringBuilder("FellesVisuals in-world smoke test\n");
    private int ticks;
    private int wait;
    private int shot = Boolean.getBoolean("fellesvisuals.arenaSmoke") ? WORLD_FIRST_SHOT + Integer.getInteger("fellesvisuals.arenaSmokeStart", Boolean.getBoolean("fellesvisuals.arenaSkySmoke") ? 13 : 2) : 0;
    private int captured;
    private int framesActive;
    private boolean created;
    private boolean positioned;
    private boolean screenshotPending;
    private boolean finished;
    private boolean pairsCompared;
    private volatile long renderedFrames;
    private long sampleStartNanos;
    private long sampleStartFrames;
    private final int[] capturedResolutionScales = new int[3];
    private SkySettings originalSettings;
    private boolean originalBobView, originalPauseOnLostFocus, originalHudHidden, originalVsync;
    private int originalRenderDistance, originalFramerate, originalGuiScale, originalFov;
    private float heldPitch = -25f, heldYaw = 25f;
    private int padX, padY = Integer.MIN_VALUE, padZ;

    /** Called only by the development mixin, after the actual camera state was extracted. */
    public static void applyWalkingBobOverride(GameRenderer renderer) {
        if (!Boolean.getBoolean("fellesvisuals.smoke")) return;
        if (activeInstance != null) activeInstance.renderedFrames++;
        if (!bobOverride) return;
        var state = renderer.gameRenderState();
        state.optionsRenderState.bobView = true;
        var entity = state.levelRenderState.cameraRenderState.entityRenderState;
        entity.isPlayer = true;
        entity.bob = maximumBob ? 0.15f : 0f;
        entity.backwardsInterpolatedWalkDistance = maximumBob ? 0.25f : 0f;
        entity.hurtTime = -1f;
        entity.isDeadOrDying = false;
    }

    @Override public void onInitializeClient() {
        if (!Boolean.getBoolean("fellesvisuals.smoke")) return;
        activeInstance = this;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (finished) return;
            try { tick(client); }
            catch (Exception error) { fail(client, "Unhandled smoke test error", error); }
        });
    }

    private void tick(Minecraft client) throws Exception {
        if (++ticks > 12000) { fail(client, "Timed out waiting for QA world or screenshots", null); return; }
        String tour = System.getProperty("fellesvisuals.smoke.only");
        if ("hub".equals(tour) || "menu".equals(tour)) { menuTour(client, "hub".equals(tour)); return; }
        if (!created) {
            boolean title = client.gui.screen() instanceof TitleScreen || client.gui.screen() instanceof dev.felle.visuals.menu.FellesTitleScreen;
            if (!title || client.gui.overlay() != null) return;
            created = true;
            rememberSettings(client);
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(8);
            // 260 is Minecraft's Unlimited option; VSync must also be off for throughput samples.
            client.options.framerateLimit().set(260);
            client.options.enableVsync().set(false);
            client.options.guiScale().set(2);
            client.options.fov().set(70);
            client.options.bobView().set(true);
            var settings = new LevelSettings("FellesVisuals QA " + runId, GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true,
                WorldDataConfiguration.DEFAULT);
            LOG.info("Creating isolated QA world FellesVisuals-QA-{}", runId);
            client.createWorldOpenFlows().createFreshLevel("FellesVisuals-QA-" + runId,
                settings, new WorldOptions(723155283L, false, false),
                WorldPresets::createNormalWorldDimensions, client.gui.screen());
            wait = 240;
            return;
        }
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        // QA can run longer than the AFK timeout; do not accidentally benchmark the 30 FPS AFK cap.
        client.getFramerateLimitTracker().onInputReceived();
        if (positioned) {
            client.player.getAbilities().flying = true;
            client.player.setXRot(heldPitch);
            client.player.setYRot(heldYaw);
            client.player.setSprinting(false);
            client.player.setDeltaMovement(0, 0, 0);
        }
        if (wait-- > 0 || screenshotPending) return;
        if (!positioned) {
            positioned = true;
            client.gui.setScreen(null);
            if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            var server = client.getSingleplayerServer();
            var id = client.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) return;
                var level = server.overworld();
                int x = player.blockPosition().getX();
                int z = player.blockPosition().getZ();
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 18;
                player.teleportTo(level, x + 0.5, y, z + 0.5, Set.of(), 25, -18, true);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time pause");
            });
            if ("hdr".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                hdrOnly = true;
                var hdr = dev.felle.visuals.hdr.HdrSettings.CONFIG;
                hdrWasEnabled = hdr.enabled; hdrExposure = hdr.exposure; hdrHighlights = hdr.highlights; hdrBloom = hdr.bloomReduction;
                hdr.enabled = false;
                originalCamera = client.options.getCameraType();
                client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                client.options.fov().set(55);
                heldPitch = 0f; heldYaw = 0f;
                var s = FellesVisualsClient.settings();
                hdrSavedAmbience = s.ambience; hdrSavedBloom = s.bloom; hdrSavedBloomStrength = s.bloomStrength;
                s.enabled = false; s.ambience = false; s.ironArena = false; s.surfaceMemory = false;
                s.weather = dev.felle.visuals.weather.WeatherMode.CLEAR; s.bloom = true; s.bloomStrength = 1f;
                var hdrServer = client.getSingleplayerServer();
                var hdrId = client.player.getUUID();
                hdrServer.execute(() -> {
                    var player = hdrServer.getPlayerList().getPlayer(hdrId);
                    if (player == null) return;
                    var level = hdrServer.overworld();
                    int x=player.blockPosition().getX(), z=player.blockPosition().getZ(), y=150;
                    var commands=hdrServer.getCommands(); var source=hdrServer.createCommandSourceStack().withSuppressedOutput();
                    commands.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone hollow", x-8,y,z-2,x+8,y+8,z+14));
                    for(int i=0;i<5;i++) {
                        String block = new String[]{"minecraft:black_concrete","minecraft:gray_concrete","minecraft:light_gray_concrete","minecraft:white_concrete","minecraft:sea_lantern"}[i];
                        commands.performPrefixedCommand(source, String.format(Locale.ROOT,"fill %d %d %d %d %d %d %s",x-7+i*3,y+1,z+10,x-5+i*3,y+5,z+10,block));
                    }
                    player.teleportTo(level,x+.5,y+3.5,z-.5,Set.of(),0,0,true);
                    player.getAbilities().flying=true; player.onUpdateAbilities();
                    commands.performPrefixedCommand(source,"time set 6000");
                });
                wait = 180; return;
            }
            if ("reflections".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                reflectionOnly = true;
                originalCamera = client.options.getCameraType();
                client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                client.options.fov().set(60);
                heldYaw = 0f; heldPitch = 20f;
                var s = FellesVisualsClient.settings();
                s.ironArena = true; s.arenaBlock = "minecraft:iron_block"; s.arenaBlocks = new java.util.ArrayList<>(java.util.List.of(s.arenaBlock));
                s.arenaAllBlocks = false; s.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.GLASS_MIRROR;
                s.arenaFog = 0f; s.arenaMotion = 0f; s.arenaReflectionQuality = 1;
                s.surfaceMemory = false; s.arenaPetals = false; s.animationSpeed = 0f;
                s.weather = dev.felle.visuals.weather.WeatherMode.CLEAR;
                var reflectionServer = client.getSingleplayerServer();
                var reflectionPlayerId = client.player.getUUID();
                reflectionServer.execute(() -> {
                    var player = reflectionServer.getPlayerList().getPlayer(reflectionPlayerId);
                    if (player == null) return;
                    var level = reflectionServer.overworld();
                    reflectionX = player.blockPosition().getX(); reflectionZ = player.blockPosition().getZ();
                    reflectionY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, reflectionX, reflectionZ) + 40;
                    var commands = reflectionServer.getCommands(); var source = reflectionServer.createCommandSourceStack().withSuppressedOutput();
                    commands.performPrefixedCommand(source, "difficulty normal");
                    commands.performPrefixedCommand(source, String.format(Locale.ROOT,
                        "fill %d %d %d %d %d %d minecraft:iron_block", reflectionX-32, reflectionY-1, reflectionZ-32, reflectionX+32, reflectionY-1, reflectionZ+32));
                    player.teleportTo(level, reflectionX+.5, reflectionY+.05, reflectionZ+.5, Set.of(), 0, 20, true);
                    player.getAbilities().flying = true; player.onUpdateAbilities();
                });
                wait = 180;
                return;
            }
            if ("themes".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                originalTheme = dev.felle.visuals.theme.AtmosphereThemes.selected();
                Path config = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
                themeConfig = config.resolve("fellesvisuals-atmosphere-themes.json");
                visualConfig = config.resolve("fellesvisuals.json");
                savedThemeFile = Files.isRegularFile(themeConfig) ? Files.readAllBytes(themeConfig) : null;
                savedVisualFile = Files.isRegularFile(visualConfig) ? Files.readAllBytes(visualConfig) : null;
                themesOnly = true;
                originalCamera = client.options.getCameraType();
                client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                heldPitch = -12f; heldYaw = 180f;
                client.options.fov().set(70);
                var scene = FellesVisualsClient.settings();
                scene.ironArena = true; scene.arenaBlock = "minecraft:iron_block"; scene.arenaBlocks = new java.util.ArrayList<>(java.util.List.of(scene.arenaBlock));
                scene.arenaAllBlocks = false; scene.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.GLASS_MIRROR;
                scene.arenaFog = 0f; scene.arenaMotion = 0f; scene.arenaReflectionQuality = 1;
                scene.surfaceMemory = false; scene.arenaPetals = false;
                var themeServer = client.getSingleplayerServer();
                var themePlayerId = client.player.getUUID();
                themeServer.execute(() -> {
                    var player = themeServer.getPlayerList().getPlayer(themePlayerId);
                    if (player == null) return;
                    var level = themeServer.overworld();
                    int x = player.blockPosition().getX(), z = player.blockPosition().getZ();
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 40;
                    var commands = themeServer.getCommands(); var source = themeServer.createCommandSourceStack().withSuppressedOutput();
                    commands.performPrefixedCommand(source, String.format(Locale.ROOT,
                        "fill %d %d %d %d %d %d minecraft:iron_block", x - 64, y - 1, z - 64, x + 64, y - 1, z + 64));
                    player.teleportTo(level, x + 0.5, y + 0.1, z + 0.5, Set.of(), 180, -12, true);
                    player.getAbilities().flying = true; player.onUpdateAbilities();
                });
                wait = 160;
                return;
            }
            if ("cosmetics".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                cosmeticsOnly = true;
                originalCamera = client.options.getCameraType();
                client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                client.options.fov().set(50);
                var before = FellesVisualsClient.settings();
                savedWings = before.wingsEnabled; savedBandana = before.bandanaEnabled;
                savedWingsColor = before.wingsColor; savedBandanaColor = before.bandanaColor;
                savedWingsPattern = before.wingsPattern; savedBandanaPattern = before.bandanaPattern;
                savedWingsAura = before.wingsAura; savedBandanaAura = before.bandanaAura;
                heldPitch = 0; heldYaw = 0;
                var s = FellesVisualsClient.settings();
                s.wingsEnabled = true; s.bandanaEnabled = true; s.capeEnabled = false;
                s.wingsColor = 0xffffff; s.bandanaColor = 0xffffff;
                s.enabled = false; s.weather = dev.felle.visuals.weather.WeatherMode.CLEAR;
                wait = 100;
                return;
            }
            // -PsmokeOnly=extras: only the cape, Kill Lab and in-world death stages (skip skies, weather, hub).
            if ("surface".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                surfaceOnly = true;
                return;
            }
            if ("bloom".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                bloomOnly = true;
                return;
            }
            if ("underwater".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                underwaterOnly = true;
                return;
            }
            if ("deepdark".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                deepDarkOnly = true;
                return;
            }
            if ("dimensions".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                dimensionsOnly = true;
                return;
            }
            if ("lights".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                lightsOnly = true;
                return;
            }
            if ("extras".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                shot = SKY_SHOTS + HUB_PAGES.length;
                interactionStep = 6;
                pairsCompared = true;
                padX = client.player.blockPosition().getX();
                padZ = client.player.blockPosition().getZ();
                padY = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, padX, padZ);
                wait = 60;
                return;
            }
            if ("groundwater".equals(System.getProperty("fellesvisuals.smoke.only"))) {
                heldYaw = 0f; heldPitch = 35f;
                groundWater = new dev.felle.visuals.pvp.GroundWaterSmoke(client, runId, report);
                wait = 160; return;
            }
            prepareShot(client);
            return;
        }
        if (groundWater != null) {
            if (groundWater.tick()) {
                report.append("PASS: Custom Ground water source, flow, banks, removal and solid/lava occlusion.\n");
                Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report);
                finished = true; restoreSettings(client); client.stop();
            }
            return;
        }
        if (Boolean.getBoolean("fellesvisuals.arenaSmoke") && shot >= SKY_SHOTS) {
            if (arenaUiStep == 0) {
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, "pvp"));
                arenaUiStep = 1; wait = 20; return;
            }
            if (arenaUiStep == 1) {
                arenaUiStep = 2; capture(client, "fellesvisuals-" + runId + "-arena-controls.png"); return;
            }
            if (arenaUiStep == 2) {
                client.gui.setScreen(new dev.felle.visuals.ui.ArenaBlockPickerScreen(client.gui.screen()));
                for (var child : client.gui.screen().children())
                    if (child instanceof net.minecraft.client.gui.components.EditBox field) { field.setValue("minecraft:stone"); break; }
                arenaUiStep = 3; wait = 20; return;
            }
            if (arenaUiStep == 3) {
                arenaUiStep = 4; capture(client, "fellesvisuals-" + runId + "-arena-block-picker.png"); return;
            }
            if (arenaUiStep == 4) {
                var pick = client.gui.screen().children().stream()
                    .filter(child -> child instanceof net.minecraft.client.gui.components.Button button && button.getMessage().getString().isEmpty())
                    .map(child -> (net.minecraft.client.gui.components.Button) child).findFirst().orElseThrow();
                var window = client.getWindow();
                double scale = window.getGuiScale();
                var mouse = new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0);
                client.mouseHandler.onMove(window.handle(), (pick.getX() + pick.getWidth() / 2) * scale, (pick.getY() + 10) * scale, 0, 0);
                client.mouseHandler.onButton(window.handle(), mouse, 1);
                client.mouseHandler.onButton(window.handle(), mouse, 0);
                if (!FellesVisualsClient.settings().arenaBlocks.contains("minecraft:stone")) throw new IllegalStateException("Picker did not select searched stone");
                client.gui.screen().onClose();
                if (!(client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen hub) || !hub.currentPageId().equals("pvp"))
                    throw new IllegalStateException("Picker did not preserve arena page");
                report.append("PASS: searchable block picker selected stone through mouse input and returned to Custom Ground.\n");
                arenaUiStep = 5;
            }
            report.append("PASS: arena smoke captured all four materials, selected stone, all-block mode and petal toggle in-world.\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report);
            finished = true;
            restoreSettings(client);
            client.stop();
            return;
        }
        if (reflectionOnly) {
            reflectionStage(client);
            return;
        }
        if (themesOnly) {
            themesStage(client);
            return;
        }
        if (cosmeticsOnly) {
            cosmeticsStage(client);
            return;
        }
        if (lightsOnly) {
            lightsStage(client);
            return;
        }
        if (dimensionsOnly) {
            dimensionsStage(client);
            return;
        }
        if (surfaceOnly) {
            surfaceStage(client);
            return;
        }
        if (hdrOnly) {
            hdrStage(client);
            return;
        }
        if (bloomOnly) {
            bloomStage(client);
            return;
        }
        if (underwaterOnly) {
            underwaterStage(client);
            return;
        }
        if (deepDarkOnly) {
            deepDarkStage(client);
            return;
        }
        if (shot < SKY_SHOTS) {
            int arenaIndex = shot - WORLD_FIRST_SHOT;
            if (Boolean.getBoolean("fellesvisuals.arenaSmoke") && arenaIndex >= 19 && padY != Integer.MIN_VALUE) {
                boolean loaded = true;
                for (int x : new int[] {-17, -16, -1, 0, 15, 16, 17}) for (int z : new int[] {-17, -16, -1, 0, 15, 16, 17})
                    loaded &= client.level.getBlockState(new net.minecraft.core.BlockPos(x, padY - 1, z)).is(net.minecraft.world.level.block.Blocks.IRON_BLOCK);
                if (!loaded) {
                    arenaFixtureWait += 5;
                    if (arenaFixtureWait > 400) throw new IllegalStateException("Origin fixture chunks have not arrived at the client");
                    wait = 5; return;
                }
            }
            arenaFixtureWait = 0;
            if (!PremiumSkyRenderer.active()) { fail(client, "Premium sky did not become active for shot " + shot, null); return; }
            if (shot >= RESOLUTION_FIRST_SHOT && shot < STORM_FIRST_SHOT && !sampleResolutionThroughput(client)) return;
            if (shot >= WORLD_FIRST_SHOT && !sampleResolutionThroughput(client)) return;
            if (shot == STORM_FIRST_SHOT + 1 && !strikeTriggered) {
                // Capture during the second return stroke (350 ms after the first).
                dev.felle.visuals.weather.WeatherController.previewStrike();
                strikeTriggered = true;
                wait = 8;
                return;
            }
            framesActive++;
            capture(client, filename(shot));
        } else if (shot == SKY_SHOTS + HUB_PAGES.length && interactionStep < 6) {
            interactWithHub(client);
            return;
        } else if (shot >= SKY_SHOTS + HUB_PAGES.length && extraStage < 4) {
            extras(client);
            return;
        } else if (shot < SKY_SHOTS + HUB_PAGES.length) {
            if (!pairsCompared) {
                comparePairs(client);
                pairsCompared = true;
                FellesVisualsClient.settings().style = SkyStyle.NATURAL;
                FellesVisualsClient.settings().weather = dev.felle.visuals.weather.WeatherMode.WORLD;
                FellesVisualsClient.settings().quality = SkyQuality.HIGH;
                FellesVisualsClient.settings().cloudsEnabled = true;
                var server = client.getSingleplayerServer();
                server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set 6000"));
            }
            String id = HUB_PAGES[shot - SKY_SHOTS];
            if (!(client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen) || !id.equals(hubPageShown)) {
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, id));
                hubPageShown = id;
                wait = 40;
                return;
            }
            capture(client, "fellesvisuals-" + runId + "-hub-" + id + ".png");
        } else {
            report.append("PASS: ").append(captured).append(" screenshots saved; ")
                .append(framesActive).append(" sky captures confirmed active.\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report);
            LOG.info("SMOKE PASS: {}", report);
            finished = true;
            restoreSettings(client);
            client.stop();
        }
    }

    private void prepareShot(Minecraft client) {
        FellesVisualsClient.settings().enabled = true;
        FellesVisualsClient.settings().quality = SkyQuality.HIGH;
        FellesVisualsClient.settings().brightness = 1.0f;
        FellesVisualsClient.settings().cloudsEnabled = true;
        FellesVisualsClient.settings().cloudCoverage = 0.55f;
        FellesVisualsClient.settings().animationSpeed = 1.0f;
        FellesVisualsClient.settings().showMoon = true;
        FellesVisualsClient.settings().fixedTime = false;
        FellesVisualsClient.settings().weather = dev.felle.visuals.weather.WeatherMode.WORLD;
        FellesVisualsClient.settings().premiumPrecipitation = true;
        FellesVisualsClient.settings().skyResolutionScale = 2;
        FellesVisualsClient.settings().style = shot < 6 ? SkyStyle.values()[shot / 2] : SkyStyle.COSMIC;
        heldPitch = -25f;
        heldYaw = 25f;
        bobOverride = shot == 12 || shot == 13;
        maximumBob = shot == 13;
        sampleStartNanos = 0;
        // Shot 15 is noon in the world but must render the locked midnight aurora.
        int time = (shot < 6 && shot % 2 == 0) || shot == 15 || shot == STORM_FIRST_SHOT ? 6000 : 18000;
        if (shot >= 6) {
            FellesVisualsClient.settings().quality = SkyQuality.REAL;
            FellesVisualsClient.settings().animationSpeed = 0f;
            FellesVisualsClient.settings().cloudsEnabled = shot == 10;
            if (shot == 7) FellesVisualsClient.settings().style = SkyStyle.AURORA;
            if (shot == 14) FellesVisualsClient.settings().style = SkyStyle.GALAXY;
            if (shot == 8) {
                FellesVisualsClient.settings().style = SkyStyle.NATURAL;
                heldPitch = -90f;
            }
            if (shot == 9) heldPitch = 5f;
            if (shot == 10 || shot == 11) FellesVisualsClient.settings().cloudCoverage = 0.8f;
            if (bobOverride) heldPitch = -80f;
            if (shot == 15) {
                FellesVisualsClient.settings().style = SkyStyle.AURORA;
                FellesVisualsClient.settings().fixedTime = true;
                heldPitch = -20f;
            }
            if (shot == 16) {
                FellesVisualsClient.settings().style = SkyStyle.NATURAL;
                FellesVisualsClient.settings().showMoon = false;
                heldPitch = -90f;
            }
            if (shot >= RESOLUTION_FIRST_SHOT && shot < STORM_FIRST_SHOT) {
                // Only resolution changes between these shots: identical frozen sky and camera.
                FellesVisualsClient.settings().skyResolutionScale = 1 << (shot - RESOLUTION_FIRST_SHOT);
                FellesVisualsClient.settings().style = SkyStyle.COSMIC;
                FellesVisualsClient.settings().cloudsEnabled = false;
                heldPitch = -25f;
            }
            if (shot >= STORM_FIRST_SHOT && shot < STYLES_FIRST_SHOT) {
                // Client-forced thunderstorm; the override eases in over ~50 ticks (wait is 100).
                FellesVisualsClient.settings().weather = dev.felle.visuals.weather.WeatherMode.THUNDER;
                FellesVisualsClient.settings().style = SkyStyle.NATURAL;
                FellesVisualsClient.settings().quality = SkyQuality.HIGH;
                FellesVisualsClient.settings().cloudsEnabled = true;
                FellesVisualsClient.settings().animationSpeed = 1f;
                heldPitch = -12f;
                strikeTriggered = false;
            }
        }
        if (shot >= STYLES_FIRST_SHOT && shot < WORLD_FIRST_SHOT) {
            // The new night skies, clear weather, looking up.
            SkyStyle[] styles = {SkyStyle.GALAXY, SkyStyle.NEBULA, SkyStyle.CAUSTICS, SkyStyle.AURORA};
            FellesVisualsClient.settings().style = styles[shot - STYLES_FIRST_SHOT];
            FellesVisualsClient.settings().auroraColor = dev.felle.visuals.AuroraColor.VIOLET;
            FellesVisualsClient.settings().quality = SkyQuality.HIGH;
            FellesVisualsClient.settings().cloudsEnabled = false;
            FellesVisualsClient.settings().animationSpeed = 1f;
            heldPitch = -30f;
        }
        var server = client.getSingleplayerServer();
        int worldTime = shot >= WORLD_FIRST_SHOT ? prepareWorldShot(client) : time;
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set " + worldTime));
        wait = 100;
    }

    /** Cape preview, the Kill Lab mid-animation, and a real in-world death with a Kill Lab preset. */
    private void extras(Minecraft client) throws Exception {
        String base = "fellesvisuals-" + runId + "-";
        switch (extraStage) {
            case 0 -> {
                if (extraStep++ == 0) {
                    // A plain picture, stretched onto the cape and playing as a GIF.
                    writeSmokeGif(dev.felle.visuals.cosmetics.CapeManager.folder().resolve("smoke-cape.gif"));
                    FellesVisualsClient.settings().capeName = "smoke-cape.gif";
                    FellesVisualsClient.settings().capeAnimate = true;
                    FellesVisualsClient.settings().capeEnabled = true;
                    dev.felle.visuals.cosmetics.CapeManager.reload();
                    client.gui.setScreen(new dev.felle.visuals.cosmetics.CapePreviewScreen(null));
                    wait = 50;
                    return;
                }
                report.append("Cape: ").append(dev.felle.visuals.cosmetics.CapeManager.formatLabel()).append(" error='")
                    .append(dev.felle.visuals.cosmetics.CapeManager.lastError()).append("'\n");
                if (!dev.felle.visuals.cosmetics.CapeManager.active() || !dev.felle.visuals.cosmetics.CapeManager.formatLabel().startsWith("GIF on cape · 3 frames"))
                    throw new IllegalStateException("Test GIF cape did not load: " + dev.felle.visuals.cosmetics.CapeManager.formatLabel() + " " + dev.felle.visuals.cosmetics.CapeManager.lastError());
                nextExtra();
                capture(client, base + "cape-preview.png");
            }
            case 1 -> {
                if (extraStep++ == 0) {
                    client.gui.setScreen(new dev.felle.visuals.killlab.KillLabScreen(null));
                    wait = 21; // the preview death starts 0.6 s in
                    return;
                }
                nextExtra();
                capture(client, base + "killlab.png");
            }
            case 2 -> {
                var server = client.getSingleplayerServer();
                var source = server.createCommandSourceStack().withSuppressedOutput();
                if (extraStep == 0) {
                    client.gui.setScreen(null);
                    var lab = dev.felle.visuals.killlab.KillLab.settings();
                    lab.enabled = true;
                    lab.mobPreset = "Thunder Judge";
                    heldPitch = 8f;
                    double x = padX + 0.5 - Math.sin(Math.toRadians(25)) * 6, z = padZ + 0.5 + Math.cos(Math.toRadians(25)) * 6;
                    String summon = String.format(Locale.ROOT, "summon pig %.2f %d %.2f {NoAI:1b}", x, padY, z);
                    var id = client.player.getUUID();
                    server.execute(() -> {
                        // Stand on the pad, level with the pig, so the effect is in view.
                        var player = server.getPlayerList().getPlayer(id);
                        if (player != null) player.teleportTo(server.overworld(), padX + 0.5, padY + 0.6, padZ + 0.5, Set.of(), 25, 8, true);
                        server.getCommands().performPrefixedCommand(source, summon);
                    });
                    extraStep = 1;
                    wait = 30;
                    return;
                }
                if (extraStep == 1) {
                    server.execute(() -> server.getCommands().performPrefixedCommand(source, "kill @e[type=pig]"));
                    extraStep = 2;
                    wait = 7;
                    return;
                }
                nextExtra();
                capture(client, base + "kill-world.png");
            }
            case 3 -> {
                if (extraStep++ == 0) {
                    client.gui.setScreen(new dev.felle.visuals.cosmetics.CapeLibraryScreen(null));
                    wait = 40; // thumbnails decode in the background
                    return;
                }
                nextExtra();
                capture(client, base + "cape-library.png");
            }
            default -> {}
        }
    }

    private void nextExtra() { extraStage++; extraStep = 0; }

    private boolean lightsOnly, dimensionsOnly, deepDarkOnly, underwaterOnly, bloomOnly, surfaceOnly, cosmeticsOnly, themesOnly, reflectionOnly, hdrOnly;
    private boolean hdrWasEnabled, hdrSavedAmbience, hdrSavedBloom;
    private float hdrExposure, hdrHighlights, hdrBloom, hdrSavedBloomStrength;
    private int hdrStep;

    /** A fixed bright/dark fixture, captured with HDR tuning off and on. */
    private void hdrStage(Minecraft client) throws Exception {
        var hdr = dev.felle.visuals.hdr.HdrSettings.CONFIG;
        switch (hdrStep++) {
            case 0 -> { hdr.enabled = false; wait = 40; }
            case 1 -> hdrCapture(client, "hdr-" + runId + "-off.png");
            case 2 -> { hdr.exposure = 1f; hdr.highlights = .8f; hdr.bloomReduction = .8f; hdr.enabled = true; wait = 40; }
            case 3 -> hdrCapture(client, "hdr-" + runId + "-on.png");
            case 4 -> {
                Path a = client.gameDirectory.toPath().resolve("screenshots/hdr-" + runId + "-off.png");
                Path b = client.gameDirectory.toPath().resolve("screenshots/hdr-" + runId + "-on.png");
                var baseline = javax.imageio.ImageIO.read(a.toFile());
                var tuned = javax.imageio.ImageIO.read(b.toFile());
                if (baseline == null || tuned == null || baseline.getWidth() != tuned.getWidth() || baseline.getHeight() != tuned.getHeight())
                    throw new IllegalStateException("HDR screenshots missing or mismatched");
                long brightBefore=0,brightAfter=0,brightCount=0,midBefore=0,midAfter=0,midCount=0;
                for(int y=0;y<baseline.getHeight();y++) for(int x=0;x<baseline.getWidth();x++) {
                    int ca=baseline.getRGB(x,y),cb=tuned.getRGB(x,y);
                    int luma=(((ca>>16)&255)*54+((ca>>8)&255)*183+(ca&255)*19)>>8;
                    int adjusted=(((cb>>16)&255)*54+((cb>>8)&255)*183+(cb&255)*19)>>8;
                    if(luma>=160){brightBefore+=luma;brightAfter+=adjusted;brightCount++;}
                    else if(luma>=60 && luma<=95){midBefore+=luma;midAfter+=adjusted;midCount++;}
                }
                if(brightCount<100 || midCount<100) throw new IllegalStateException("HDR fixture lacks bright or middle-tone pixels");
                double brightDelta=(brightBefore-brightAfter)/(double)brightCount, midDelta=(midBefore-midAfter)/(double)midCount;
                report.append("HDR pixel comparison (SDR framebuffer; not a hardware HDR measurement): bright delta=").append(brightDelta).append(", mid delta=").append(midDelta).append('\n');
                if (brightDelta < 3 || Math.abs(midDelta) > 6 || brightDelta <= Math.abs(midDelta)) throw new IllegalStateException("HDR tuning did not preferentially reduce bright pixels");
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, "hdr")); wait = 50;
            }
            case 5 -> {
                if (!(client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen hub) || !hub.currentPageId().equals("hdr"))
                    throw new IllegalStateException("HDR controls did not open");
                hdrCapture(client, "hdr-" + runId + "-controls.png");
            }
            default -> {
                Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-hdr-" + runId + ".txt"), report);
                finished=true; restoreSettings(client); client.stop();
            }
        }
    }
    private int menuStep, menuWait;
    private dev.felle.visuals.menu.MenuSettings.ButtonStyle menuButtons;

    /** Main menu and hub tour: every scene, then every hub tab, one screenshot each. No world is created. */
    private void menuTour(Minecraft client, boolean hubOnly) {
        if (menuWait > 0) { menuWait--; return; }
        var menu = dev.felle.visuals.menu.MenuSettings.get();
        // DEFAULT is shot with Minecraft's own buttons too: the regular panorama, logo and buttons.
        String[] themes = hubOnly ? new String[0] : new String[] {"NEBULA", "ECLIPSE", "SINGULARITY", "SAKURA", "DEFAULT"};
        String[] hubPages = hubOnly
                ? new String[] {"home", "sky", "weather", "stretch", "motion", "motion-lab", "pvp", "interface", "music", "cosmetics", "settings", "search"}
                : new String[] {"home", "sky", "modules", "search", "clouds", "cosmetics", "settings"};
        if (menuStep == 0) {
            if (client.gui.overlay() != null || client.gui.screen() == null) return;
            if (!hubOnly && !(client.gui.screen() instanceof dev.felle.visuals.menu.FellesTitleScreen)) return;
            client.options.guiScale().set(2);
            client.resizeGui();
            if (hubOnly) client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(client.gui.screen(), "home"));
            else menu.theme = dev.felle.visuals.menu.MenuTheme.NEBULA;
            menuStep = 1;
            menuWait = 160;
            return;
        }
        int shot = menuStep - 1;
        if (shot < themes.length) {
            Screenshot.grab(client.gameDirectory, "menu-" + themes[shot].toLowerCase(Locale.ROOT) + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> {});
            if (shot + 1 < themes.length) {
                menu.theme = dev.felle.visuals.menu.MenuTheme.valueOf(themes[shot + 1]);
                if (menu.theme.panorama()) { menuButtons = menu.buttonStyle; menu.buttonStyle = dev.felle.visuals.menu.MenuSettings.ButtonStyle.DEFAULT; }
            } else {
                if (menuButtons != null) menu.buttonStyle = menuButtons;
                menu.theme = dev.felle.visuals.menu.MenuTheme.NEBULA;
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(client.gui.screen(), hubPages[0]));
            }
            menuStep++;
            menuWait = 90;
            return;
        }
        int page = shot - themes.length;
        if (page < hubPages.length) {
            Screenshot.grab(client.gameDirectory, (hubOnly ? "glass-hub-" : "hub-") + hubPages[page] + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> {});
            if (page + 1 < hubPages.length) {
                boolean search = hubPages[page + 1].equals("search");
                var hub = new dev.felle.visuals.ui.FellesHubScreen(new dev.felle.visuals.menu.FellesTitleScreen(), search ? "modules" : hubPages[page + 1]);
                if (hubPages[page + 1].equals("motion-lab"))
                    client.gui.setScreen(new dev.felle.visuals.motion.MotionLabScreen(hub));
                else client.gui.setScreen(hub);
                if (search) hub.searchFor("fog");
            }
            menuStep++;
            menuWait = 50;
            return;
        }
        finished = true;
        client.stop();
    }

    private void hdrCapture(Minecraft client, String filename) {
        screenshotPending = true;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            Path file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
            if (!Files.isRegularFile(file)) { fail(client,"HDR screenshot missing: " + message.getString(),null); return; }
            report.append(file.toAbsolutePath()).append('\n'); screenshotPending=false; wait=15;
        }));
    }
    private int reflectionX, reflectionY, reflectionZ, reflectionCase, reflectionStage, reflectionReadyWait;
    private boolean puddleFixtureConfigured;
    private static final String[] REFLECTION_CASES = {"player", "zombie", "item", "puddle-zombie"};
    /** Separate positive and negative screenshots: inspect the floor, not the entity above it. */
    private void reflectionStage(Minecraft client) throws Exception {
        if (reflectionCase == REFLECTION_CASES.length) {
            report.append("Captured reflection on/off pairs with the same entities. Inspect the floor and independently-moving item; pixel changes alone are not proof of reflections.\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-reflections-" + runId + ".txt"), report);
            finished = true; restoreSettings(client); client.stop(); return;
        }
        if (reflectionCase == 3 && !puddleFixtureConfigured) {
            puddleFixtureConfigured = true;
            var settings = FellesVisualsClient.settings();
            settings.ironArena = false; settings.surfaceMemory = true; settings.puddles = true;
            settings.puddleCoverage = 1f; settings.puddleReflection = 1f; settings.puddleRipples = 0f;
            dev.felle.visuals.surface.SurfaceMemory.forceWetness(1f);
            reflectionReadyWait = 0; wait = 100; return;
        }
        boolean surfaceReady = reflectionCase == 3
                ? dev.felle.visuals.surface.SurfaceMemory.hasReflectivePuddles()
                : dev.felle.visuals.pvp.IronArena.hasFloor();
        if (!surfaceReady || !PremiumSkyRenderer.environmentActiveThisFrame()) {
            reflectionReadyWait += 5;
            if (reflectionReadyWait > 900) throw new IllegalStateException("Reflection fixture surface not ready: " + REFLECTION_CASES[reflectionCase]);
            wait = 5; return;
        }
        reflectionReadyWait = 0;
        if (reflectionStage == 0 || reflectionStage == 2) {
            boolean enabled = reflectionStage == 0;
            int current = reflectionCase;
            client.options.setCameraType(current == 0 ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
            dev.felle.visuals.pvp.EntityReflections.debugDisable = !enabled;
            if (enabled) {
                var server = client.getSingleplayerServer(); var id = client.player.getUUID();
                server.execute(() -> {
                    var player = server.getPlayerList().getPlayer(id); if (player == null) return;
                    var source = server.createCommandSourceStack().withSuppressedOutput(); var commands = server.getCommands();
                    commands.performPrefixedCommand(source, "kill @e[tag=felles_reflection_qa]");
                    player.setInvisible(false);
                    if (current == 1 || current == 3) commands.performPrefixedCommand(source, String.format(Locale.ROOT,
                        "summon minecraft:zombie %.1f %d %.1f {Tags:[\"felles_reflection_qa\"],NoAI:1b,Silent:1b,PersistenceRequired:1b}", reflectionX+.5, reflectionY, reflectionZ+5.5));
                    if (current == 2) commands.performPrefixedCommand(source, String.format(Locale.ROOT,
                        "summon minecraft:item %.1f %d %.1f {Tags:[\"felles_reflection_qa\"],Item:{id:\"minecraft:diamond\",count:1},PickupDelay:32767,Age:-32768}", reflectionX+.5, reflectionY, reflectionZ+4.5));
                });
            }
            reflectionStage++; wait = 80; return;
        }
        if (client.player.isInvisible()) throw new IllegalStateException("Player unexpectedly invisible for reflection capture");
        if (reflectionCase > 0) {
            boolean present = false;
            for (var entity : client.level.entitiesForRendering())
                if (entity.getY() > reflectionY - 1 && Math.abs(entity.getX() - reflectionX) < 3 && Math.abs(entity.getZ() - reflectionZ) < 8
                    && (reflectionCase == 1 || reflectionCase == 3 ? entity.getType() == net.minecraft.world.entity.EntityTypes.ZOMBIE
                                             : entity.getType() == net.minecraft.world.entity.EntityTypes.ITEM)) { present = true; break; }
            if (!present) throw new IllegalStateException("Reflection fixture entity failed to spawn: " + REFLECTION_CASES[reflectionCase]);
        }
        String filename = "reflections-" + runId + "-" + REFLECTION_CASES[reflectionCase] + (reflectionStage == 1 ? "-reflection-on.png" : "-reflection-off.png");
        screenshotPending = true;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            try {
                Path file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
                if (!Files.isRegularFile(file) || Files.size(file) == 0) throw new IllegalStateException("Missing " + file);
                report.append(file.toAbsolutePath()).append(" camera=").append(client.player.position()).append(" yaw=").append(heldYaw).append(" pitch=").append(heldPitch).append("\n");
                if (reflectionStage == 1) reflectionStage = 2;
                else {
                    Path positive = client.gameDirectory.toPath().resolve("screenshots").resolve("reflections-" + runId + "-" + REFLECTION_CASES[reflectionCase] + "-reflection-on.png");
                    report.append("Lower floor region difference (start y=75%; inspect images; not a reflection assertion): ").append(difference(positive, file, .75)).append("\n");
                    reflectionCase++; reflectionStage = 0;
                }
                screenshotPending = false; wait = 30;
            } catch (Exception e) { fail(client, "Reflection screenshot failed", e); }
        }));
    }
    /** -PsmokeTheme=WINTER shoots just that theme. */
    private static final dev.felle.visuals.theme.AtmosphereThemes.Theme[] THEME_SHOTS = themeShots();
    private static dev.felle.visuals.theme.AtmosphereThemes.Theme[] themeShots() {
        String only = System.getProperty("fellesvisuals.smoke.theme");
        if (only != null && !only.isBlank()) return new dev.felle.visuals.theme.AtmosphereThemes.Theme[] {dev.felle.visuals.theme.AtmosphereThemes.Theme.valueOf(only)};
        return dev.felle.visuals.theme.AtmosphereThemes.Theme.values();
    }
    private int themeShot, themeArenaWait;
    private dev.felle.visuals.theme.AtmosphereThemes.Theme appliedTheme, originalTheme;
    private Path themeConfig, visualConfig;
    private byte[] savedThemeFile, savedVisualFile;
    private void themesStage(Minecraft client) throws Exception {
        if (themeShot >= THEME_SHOTS.length * 2) {
            report.append("Theme screenshots captured; visually inspect each pair.\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-themes-" + runId + ".txt"), report);
            finished = true;
            restoreSettings(client);
            client.stop();
            return;
        }
        var theme = THEME_SHOTS[themeShot / 2];
        if (appliedTheme != theme) {
            dev.felle.visuals.theme.AtmosphereThemes.select(theme);
            heldYaw = 180f;
            heldPitch = theme.name().equals("ECLIPSE") ? -17f
                    : theme == dev.felle.visuals.theme.AtmosphereThemes.Theme.SOLSTICE ? -3f : -12f;
            appliedTheme = theme;
            wait = 100;
            return;
        }
        if (!dev.felle.visuals.pvp.IronArena.hasFloor() || !PremiumSkyRenderer.environmentActiveThisFrame()) {
            themeArenaWait += 5;
            if (themeArenaWait > 600) throw new IllegalStateException("Theme arena floor or reflected sky did not become ready");
            wait = 5;
            return;
        }
        themeArenaWait = 0;
        String filename = "themes-" + runId + "-" + theme.name().toLowerCase(Locale.ROOT) + "-" + (themeShot % 2) + ".png";
        screenshotPending = true;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            try {
                Path file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
                if (!Files.isRegularFile(file) || Files.size(file) == 0) throw new IllegalStateException("Missing " + file);
                report.append(file.toAbsolutePath()).append("\n");
                themeShot++; screenshotPending = false; wait = 35;
            } catch (Exception e) { fail(client, "Theme screenshot failed", e); }
        }));
    }
    private static void restoreFile(Path file, byte[] contents) throws java.io.IOException {
        if (contents == null) Files.deleteIfExists(file); else Files.write(file, contents);
    }

    private net.minecraft.client.CameraType originalCamera;
    private int cosmeticShot;
    private boolean savedWings, savedBandana, savedWingsAura, savedBandanaAura;
    private int savedWingsColor, savedBandanaColor;
    private String savedWingsPattern, savedBandanaPattern;
    private static final String[] COSMETICS = {"FIRE", "GALAXY", "STORM", "DIVINE_GOLD", "ECLIPSE", "PRISMATIC", "SOLID"};
    private void cosmeticsStage(Minecraft client) throws Exception {
        if (cosmeticShot >= COSMETICS.length * 2) {
            report.append("Cosmetic screenshots captured; inspect appearance and motion separately.\n");
            Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-cosmetics-" + runId + ".txt"), report);
            finished = true;
            restoreSettings(client);
            if (originalCamera != null) client.options.setCameraType(originalCamera);
            client.stop();
            return;
        }
        String pattern = COSMETICS[cosmeticShot / 2];
        var settings = FellesVisualsClient.settings();
        // The first shot of each pattern shows its aura, the second shows it with the aura toggled off.
        boolean aura = cosmeticShot % 2 == 0;
        if (!pattern.equals(settings.wingsPattern) || !pattern.equals(settings.bandanaPattern) || settings.wingsAura != aura) {
            settings.wingsPattern = pattern; settings.bandanaPattern = pattern;
            settings.wingsAura = aura; settings.bandanaAura = aura;
            wait = 40;
            return;
        }
        String filename = "cosmetics-" + runId + "-" + pattern.toLowerCase(Locale.ROOT) + "-" + (cosmeticShot % 2) + ".png";
        screenshotPending = true;
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            try {
                Path file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
                if (!Files.isRegularFile(file) || Files.size(file) == 0) throw new IllegalStateException("Missing " + file);
                report.append(file.toAbsolutePath()).append("\n");
                cosmeticShot++; screenshotPending = false; wait = 30;
            } catch (Exception e) { fail(client, "Cosmetic screenshot failed", e); }
        }));
    }
    private int surfaceStep, surfaceX, surfaceY, surfaceZ;

    /** -PsmokeOnly=surface: the air around you turned desert at noon, swamp at night, then snowy plains at night (aurora). */
    private void surfaceStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var c = server.getCommands();
        // Standing on the ground nearby, so the mist, grade and fireflies have terrain to show on.
        if (surfaceStep == 0) {
            surfaceX = client.player.blockPosition().getX() + 64; surfaceZ = client.player.blockPosition().getZ();
            surfaceY = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, surfaceX, surfaceZ);
        }
        int x = surfaceX, z = surfaceZ, y = surfaceY;
        String box = String.format(Locale.ROOT, "%d %d %d %d %d %d", x - 16, y - 8, z - 16, x + 16, y + 8, z + 16);
        switch (surfaceStep++) {
            case 0 -> {
                var s = FellesVisualsClient.settings();
                s.ambience = true; s.ambienceSurface = true; s.ambienceAurora = true;
                s.style = dev.felle.visuals.SkyStyle.NATURAL;
                s.fixedTime = false;
                heldPitch = 10f;
                server.execute(() -> {
                    var player = server.getPlayerList().getPlayer(client.player.getUUID());
                    if (player != null) player.teleportTo(server.overworld(), x + 0.5, y + 2.5, z + 0.5, Set.of(), 0, 10, true);
                    c.performPrefixedCommand(source, "weather clear");
                    c.performPrefixedCommand(source, "fillbiome " + box + " minecraft:desert");
                    c.performPrefixedCommand(source, "time set 6000");
                });
                wait = 140;
            }
            case 1 -> {
                LOG.info("surface probe desert: clock {} darken {} desert {}", client.level.getOverworldClockTime(), client.level.getSkyDarken(),
                    dev.felle.visuals.ambience.SurfaceAmbience.desert());
                capture(client, "fellesvisuals-" + runId + "-desert.png");
            }
            case 2 -> {
                FellesVisualsClient.settings().style = dev.felle.visuals.SkyStyle.NATURAL;
                FellesVisualsClient.settings().fixedTime = false;
                server.execute(() -> {
                    c.performPrefixedCommand(source, "fillbiome " + box + " minecraft:swamp");
                    c.performPrefixedCommand(server.createCommandSourceStack(), "time set 18000");
                });
                wait = 180;
            }
            case 3 -> {
                LOG.info("surface probe swamp: clock {} darken {} swamp {}", client.level.getOverworldClockTime(), client.level.getSkyDarken(),
                    dev.felle.visuals.ambience.SurfaceAmbience.swamp());
                capture(client, "fellesvisuals-" + runId + "-swamp.png");
            }
            case 4 -> {
                heldPitch = -18f;
                // The capture handler puts the clock and sky style back after each shot: night and Natural again.
                FellesVisualsClient.settings().style = dev.felle.visuals.SkyStyle.NATURAL;
                FellesVisualsClient.settings().fixedTime = false;
                server.execute(() -> {
                    c.performPrefixedCommand(source, "fillbiome " + box + " minecraft:snowy_plains");
                    c.performPrefixedCommand(source, "time set 18000");
                });
                wait = 320;
            }
            case 5 -> {
                var eyePos = net.minecraft.core.BlockPos.containing(client.player.getEyePosition());
                LOG.info("surface probe sky: biome {} sky {} rain {} darken {} style {} auroraOn {}",
                    client.level.getBiome(eyePos).unwrapKey().map(Object::toString).orElse("?"), client.level.canSeeSky(eyePos),
                    client.level.getRainLevel(1f), client.level.getSkyDarken(), FellesVisualsClient.settings().style, FellesVisualsClient.settings().ambienceAurora);
                LOG.info("surface probe: aurora {} swamp {} desert {}", dev.felle.visuals.ambience.SurfaceAmbience.aurora(),
                    dev.felle.visuals.ambience.SurfaceAmbience.swamp(), dev.felle.visuals.ambience.SurfaceAmbience.desert());
                capture(client, "fellesvisuals-" + runId + "-aurora.png");
            }
            default -> {
                report.append("PASS: surface stage" + System.lineSeparator());
                try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
                LOG.info("SMOKE PASS: {}", report);
                finished = true;
                restoreSettings(client);
                client.stop();
            }
        }
    }
    private int bloomStep;

    /** -PsmokeOnly=bloom: a closed dark room with a row of light sources (and a snow block, which must not glow); one shot. */
    private void bloomStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var c = server.getCommands();
        int x = client.player.blockPosition().getX(), z = client.player.blockPosition().getZ(), y = 150;
        switch (bloomStep++) {
            case 0 -> {
                FellesVisualsClient.settings().bloom = true;
                heldPitch = 18f;
                heldYaw = 0f;
                server.execute(() -> {
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d stone hollow", x - 10, y, z - 3, x + 10, y + 10, z + 20));
                    String[] lights = {"glowstone", "sea_lantern", "redstone_lamp[lit=true]", "lava", "torch", "soul_lantern",
                        "end_rod", "shroomlight", "snow_block", "magma_block", "amethyst_cluster", "jack_o_lantern"};
                    for (int i = 0; i < lights.length; i++) {
                        int lx = x - 8 + Math.round(i * 16f / (lights.length - 1));
                        boolean floor = lights[i].equals("lava") || lights[i].equals("magma_block");
                        c.performPrefixedCommand(source, String.format(Locale.ROOT, "setblock %d %d %d %s", lx, floor ? y : y + 1, z + 9, lights[i]));
                    }
                    c.performPrefixedCommand(source, "time set 18000");
                    var player = server.getPlayerList().getPlayer(client.player.getUUID());
                    if (player != null) player.teleportTo(server.overworld(), x + 0.5, y + 3, z - 1.5, Set.of(), 0, 18, true);
                });
                wait = 200;
            }
            case 1 -> capture(client, "fellesvisuals-" + runId + "-bloom.png");
            default -> {
                report.append("PASS: bloom stage" + System.lineSeparator());
                try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
                LOG.info("SMOKE PASS: {}", report);
                finished = true;
                restoreSettings(client);
                client.stop();
            }
        }
    }
    private int underwaterStep;

    /** -PsmokeOnly=underwater: a warm-ocean tank open to the morning sky, seen from six blocks down; one shot. */
    private void underwaterStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var c = server.getCommands();
        int x = client.player.blockPosition().getX(), z = client.player.blockPosition().getZ(), y = 100;
        switch (underwaterStep++) {
            case 0 -> {
                FellesVisualsClient.settings().ambience = true;
                FellesVisualsClient.settings().ambienceUnderwater = true;
                heldPitch = -10f;
                heldYaw = 0f;
                server.execute(() -> {
                    String box = String.format(Locale.ROOT, "%d %d %d %d %d %d", x - 14, y, z - 6, x + 14, y + 20, z + 26);
                    c.performPrefixedCommand(source, "fill " + box + " stone hollow");
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d sand", x - 13, y, z - 5, x + 13, y, z + 25));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d water", x - 13, y + 1, z - 5, x + 13, y + 18, z + 25));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", x - 14, y + 20, z - 6, x + 14, y + 20, z + 26));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d prismarine", x + 3, y + 1, z + 14, x + 5, y + 11, z + 16));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d seagrass replace water", x - 9, y + 1, z + 6, x - 4, y + 1, z + 20));
                    c.performPrefixedCommand(source, "fillbiome " + box + " minecraft:warm_ocean");
                    c.performPrefixedCommand(source, "time set 2500");
                    c.performPrefixedCommand(source, "weather clear");
                    c.performPrefixedCommand(source, "effect give @a minecraft:water_breathing 60 0 true");
                    var player = server.getPlayerList().getPlayer(client.player.getUUID());
                    if (player != null) player.teleportTo(server.overworld(), x + 0.5, y + 11, z + 0.5, Set.of(), 0, -10, true);
                });
                wait = 300;
            }
            case 1 -> {
                LOG.info("underwater probe: amount {} depth {}", dev.felle.visuals.ambience.UnderwaterAmbience.amount(),
                    dev.felle.visuals.ambience.UnderwaterAmbience.depth());
                capture(client, "fellesvisuals-" + runId + "-underwater.png");
            }
            default -> {
                report.append("PASS: underwater stage\n");
                try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
                LOG.info("SMOKE PASS: {}", report);
                finished = true;
                restoreSettings(client);
                client.stop();
            }
        }
    }
    private int deepDarkStep;

    /** -PsmokeOnly=deepdark: an underground sculk cavern turned into the Deep Dark biome; one shot. */
    private void deepDarkStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var c = server.getCommands();
        int x = client.player.blockPosition().getX(), z = client.player.blockPosition().getZ(), y = -30;
        switch (deepDarkStep++) {
            case 0 -> {
                FellesVisualsClient.settings().ambience = true;
                FellesVisualsClient.settings().ambienceDeepDark = true;
                heldPitch = 6f;
                server.execute(() -> {
                    // /fill and /fillbiome stop at 32768 blocks: 33 x 18 x 45 stays under it.
                    String box = String.format(Locale.ROOT, "%d %d %d %d %d %d", x - 16, y - 1, z - 4, x + 16, y + 16, z + 40);
                    c.performPrefixedCommand(source, "fill " + box + " deepslate hollow");
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d sculk", x - 15, y - 1, z - 3, x + 15, y - 1, z + 39));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d sculk", x - 15, y, z + 39, x + 15, y + 15, z + 39));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d deepslate_bricks", x + 4, y, z + 22, x + 6, y + 15, z + 24));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "setblock %d %d %d sculk_sensor", x - 3, y, z + 12));
                    c.performPrefixedCommand(source, String.format(Locale.ROOT, "setblock %d %d %d sculk_catalyst", x + 2, y, z + 16));
                    c.performPrefixedCommand(source, "fillbiome " + box + " minecraft:deep_dark");
                    c.performPrefixedCommand(source, "time set 18000");
                    var player = server.getPlayerList().getPlayer(client.player.getUUID());
                    if (player != null) player.teleportTo(server.overworld(), x + 0.5, y + 1.6, z + 0.5, Set.of(), 0, 6, true);
                });
                wait = 300;
            }
            case 1 -> {
                var eye = net.minecraft.core.BlockPos.containing(client.player.getEyePosition());
                LOG.info("deep dark probe: amount {} biome {} eye {}", dev.felle.visuals.ambience.BiomeAmbience.deepDark(),
                    client.level.getBiome(eye).unwrapKey().map(Object::toString).orElse("?"), eye);
                capture(client, "fellesvisuals-" + runId + "-deepdark.png");
            }
            default -> {
                report.append("PASS: deep dark stage\n");
                try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
                LOG.info("SMOKE PASS: {}", report);
                finished = true;
                restoreSettings(client);
                client.stop();
            }
        }
    }
    private int dimensionsStep;

    /** -PsmokeOnly=dimensions: one shot in the Nether (ash, embers, haze, grade), one in the End (motes, ribbons). */
    private void dimensionsStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var c = server.getCommands();
        switch (dimensionsStep++) {
            case 0 -> {
                FellesVisualsClient.settings().ambience = true;
                heldPitch = 8f;
                server.execute(() -> {
                    c.performPrefixedCommand(source, "execute in minecraft:the_nether run forceload add 0 0");
                    c.performPrefixedCommand(source, "execute in minecraft:the_nether run fill -6 60 -6 6 70 6 air");
                    c.performPrefixedCommand(source, "execute in minecraft:the_nether run fill -6 59 -6 6 59 6 netherrack");
                    c.performPrefixedCommand(source, "execute in minecraft:the_nether run fill 3 59 3 5 59 5 lava");
                    c.performPrefixedCommand(source, "execute in minecraft:the_nether run tp @a 0 60.5 0 0 8");
                });
                wait = 260;
            }
            case 1 -> capture(client, "fellesvisuals-" + runId + "-nether.png");
            case 2 -> {
                heldPitch = -12f;
                server.execute(() -> c.performPrefixedCommand(source, "execute in minecraft:the_end run tp @a 0 95 60 180 -12"));
                wait = 260;
            }
            case 3 -> capture(client, "fellesvisuals-" + runId + "-end.png");
            default -> {
                report.append("PASS: dimensions stage\n");
                try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
                LOG.info("SMOKE PASS: {}", report);
                finished = true;
                restoreSettings(client);
                client.stop();
            }
        }
    }
    private int lightsStep;

    /** -PsmokeOnly=lights: a dark stone room with a soul lantern, a torch, a redstone torch and amethyst, at midnight. */
    private void lightsStage(Minecraft client) {
        var server = client.getSingleplayerServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var id = client.player.getUUID();
        if (lightsStep == 0) {
            lightsStep = 1;
            FellesVisualsClient.settings().coloredLights = true;
            FellesVisualsClient.settings().coloredLightStrength = 1f;
            heldPitch = 20f;
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) return;
                int x = player.blockPosition().getX(), z = player.blockPosition().getZ(), y = 200;
                var c = server.getCommands();
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d stone hollow", x - 8, y - 1, z - 2, x + 8, y + 6, z + 14));
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "setblock %d %d %d soul_lantern", x - 4, y, z + 8));
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "setblock %d %d %d torch", x + 4, y, z + 8));
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "setblock %d %d %d redstone_torch", x, y, z + 12));
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d amethyst_block", x - 7, y, z + 13, x - 5, y + 1, z + 13));
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d sculk", x + 5, y - 1, z + 2, x + 7, y - 1, z + 6));
                c.performPrefixedCommand(source, "time set 18000");
                c.performPrefixedCommand(source, "item replace entity @a weapon.offhand with soul_torch");
                // A second room, dark, to show the held (dynamic) soul torch on its own.
                c.performPrefixedCommand(source, String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d stone hollow", x - 40, y - 1, z - 6, x - 24, y + 6, z + 10));
                player.teleportTo(server.overworld(), x - 32 + 0.5, y + 0.5, z - 3 + 0.5, java.util.Set.of(), 0, 35, true);
            });
            wait = 200;
            return;
        }
        if (lightsStep == 1) {
            lightsStep = 2;
            report.append("Coloured light sections: ").append(dev.felle.visuals.lighting.ColorLightField.active()).append('\n');
            capture(client, "fellesvisuals-" + runId + "-lights.png");
            return;
        }
        report.append("PASS: lights stage\n");
        try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report); } catch (Exception ignored) {}
        LOG.info("SMOKE PASS: {}", report);
        finished = true;
        restoreSettings(client);
        client.stop();
    }

    private static void writeSmokeGif(java.nio.file.Path file) throws Exception {
        var writer = javax.imageio.ImageIO.getImageWritersByFormatName("gif").next();
        try (var out = javax.imageio.ImageIO.createImageOutputStream(java.nio.file.Files.newOutputStream(file))) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int color : new int[] {0xFFE03030, 0xFF30C050, 0xFF3070F0}) {
                var frame = new java.awt.image.BufferedImage(60, 96, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var g = frame.createGraphics();
                g.setColor(new java.awt.Color(color, true));
                g.fillRect(0, 0, 60, 96);
                g.setColor(java.awt.Color.WHITE);
                g.fillOval(15, 30, 30, 36);
                g.dispose();
                writer.writeToSequence(new javax.imageio.IIOImage(frame, null, null), null);
            }
            writer.endWriteSequence();
        }
        writer.dispose();
    }

    /** Ground-level shots: a flat pad (grass, then iron) beside the player, rain/snow/wind and the arena. */
    private int prepareWorldShot(Minecraft client) {
        var s = FellesVisualsClient.settings();
        int index = shot - WORLD_FIRST_SHOT;
        s.style = SkyStyle.NATURAL;
        s.quality = SkyQuality.HIGH;
        s.cloudsEnabled = true;
        s.animationSpeed = 1f;
        s.skyResolutionScale = 1;
        s.surfaceMemory = true;
        s.puddles = true;
        s.windStrength = index == 1 ? 1f : 0.5f;
        s.ironArena = index >= 2;
        s.arenaFog = 0.6f;
        s.arenaStyle = index >= 8 ? dev.felle.visuals.pvp.ArenaStyle.SAKURA_WATER
                : index >= 6 ? dev.felle.visuals.pvp.ArenaStyle.GLASS_MIRROR
                : index >= 4 ? dev.felle.visuals.pvp.ArenaStyle.CLOUD : dev.felle.visuals.pvp.ArenaStyle.DARK_WATER;
        s.arenaBlock = index == 10 || index == 12 ? "minecraft:stone" : "minecraft:iron_block"; s.arenaBlocks = new java.util.ArrayList<>(java.util.List.of(s.arenaBlock));
        s.arenaAllBlocks = index == 11;
        s.arenaPetals = index != 12;
        s.arenaPetalDensity = index == 12 ? 0f : 0.5f; s.arenaMotion = 0.65f;
        s.neutralRainSplashes = true;
        s.rainStreakOpacity = 0.5f; s.rainStreakWidth = 0.6f;
        s.cloudCoverage = index >= 8 ? 0.45f : 0.9f; s.fixedTime = index < 8;
        s.weather = index == 0 || (index >= 3 && index < 8) ? dev.felle.visuals.weather.WeatherMode.RAIN
                : index == 1 ? dev.felle.visuals.weather.WeatherMode.SNOW : dev.felle.visuals.weather.WeatherMode.CLEAR;
        dev.felle.visuals.surface.SurfaceMemory.forceWetness(index == 0 ? 1f : 0f);
        heldPitch = index == 5 || index == 7 ? 65f : index >= 2 ? 14f : 30f;
        // Identical flat, still mirrors make the visible cloud toggle a reflection regression.
        if (index >= 13) {
            s.style = index == 15 ? SkyStyle.AURORA : SkyStyle.SAKURA;
            s.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.GLASS_MIRROR;
            s.arenaBlock = "minecraft:iron_block"; s.arenaBlocks = new java.util.ArrayList<>(java.util.List.of(s.arenaBlock)); s.arenaAllBlocks = false;
            s.arenaMotion = 0f; s.arenaFog = 0.25f; s.arenaPetals = false; s.arenaPetalDensity = 0f;
            s.animationSpeed = 0f; s.windStrength = 0f;
            s.surfaceMemory = false; s.puddles = false;
            s.cloudCoverage = 0.65f; s.cloudsEnabled = index == 13;
            s.fixedTime = index == 15;
            s.weather = dev.felle.visuals.weather.WeatherMode.CLEAR;
            heldPitch = index == 16 ? 70f : index == 17 ? 30f : 14f;
            heldYaw = index == 17 ? 90f : 25f;
        }
        if (index == 16 || index == 17) client.options.renderDistance().set(12);
        if (index == 18) {
            s.style = SkyStyle.SAKURA; s.arenaStyle = dev.felle.visuals.pvp.ArenaStyle.SAKURA_WATER;
            s.arenaPetals = true; s.arenaPetalDensity = 0.5f; s.arenaMotion = 0.65f; s.arenaFog = 0.6f;
            s.animationSpeed = 1f; s.cloudsEnabled = true; s.cloudCoverage = 0.42f; s.windStrength = 0.2f;
            heldPitch = 14f; heldYaw = 25f;
        }
        s.arenaReflectionQuality = index >= 23 ? 3 : 2;
        if (index >= 19) {
            s.ironArena = true; s.arenaBlock = "minecraft:iron_block"; s.arenaBlocks = new java.util.ArrayList<>(java.util.List.of(s.arenaBlock)); s.arenaAllBlocks = false;
            s.style = index == 20 ? SkyStyle.SAKURA : index >= 23 ? SkyStyle.AURORA : SkyStyle.NATURAL;
            s.arenaStyle = index == 20 ? dev.felle.visuals.pvp.ArenaStyle.SAKURA_WATER
                : index == 21 || index == 22 ? dev.felle.visuals.pvp.ArenaStyle.DARK_WATER : dev.felle.visuals.pvp.ArenaStyle.GLASS_MIRROR;
            s.arenaPetals = index == 20; s.arenaPetalDensity = index == 20 ? 1f : 0.5f;
            s.arenaMotion = index == 20 || index == 21 || index == 22 ? 1f : 0f;
            s.arenaFog = index == 20 ? 0.45f : 0f;
            s.animationSpeed = 0f; s.windStrength = index == 20 ? 0.2f : 0f;
            s.cloudsEnabled = index < 23; s.cloudCoverage = 0.6f;
            s.fixedTime = index >= 23; s.weather = dev.felle.visuals.weather.WeatherMode.CLEAR;
            s.surfaceMemory = false; s.steadyView = index != 24;
            heldPitch = index == 19 ? 28f : 14f; heldYaw = 25f;
            bobOverride = index == 24; maximumBob = index == 24;
        }
        if (s.arenaStyle == dev.felle.visuals.pvp.ArenaStyle.SAKURA_WATER && s.ironArena) {
            // Petals depend on both the world theme and the floor's density. Isolate those from the saved dev profile.
            if (arenaSavedTheme == null) arenaSavedTheme = AtmosphereThemes.snapshot();
            var theme = AtmosphereThemes.snapshot();
            theme.theme = AtmosphereThemes.Theme.SAKURA;
            theme.petalDensity = s.arenaPetalDensity;
            AtmosphereThemes.restore(theme);
        } else if (arenaSavedTheme != null) {
            AtmosphereThemes.restore(arenaSavedTheme);
            arenaSavedTheme = null;
        }
        String block = index >= 10 && index <= 12 ? "minecraft:stone" : index >= 2 ? "minecraft:iron_block" : "minecraft:grass_block";
        var server = client.getSingleplayerServer();
        var id = client.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null) return;
            var level = server.overworld();
            boolean originFixture = index >= 19 || Boolean.getBoolean("fellesvisuals.arenaSmoke");
            if (originFixture) {
                // Load before querying terrain height as well as before /fill; unloaded height is minY.
                for (int cx = -5; cx <= 5; cx++) for (int cz = -5; cz <= 5; cz++) level.getChunk(cx, cz);
            }
            if (padY == Integer.MIN_VALUE) {
                padX = originFixture ? 0 : player.blockPosition().getX();
                padZ = originFixture ? 0 : player.blockPosition().getZ();
                padY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, padX, padZ) + 64;
            }
            var commands = server.getCommands();
            var source = server.createCommandSourceStack().withSuppressedOutput();
            commands.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d air", padX - 16, padY, padZ - 16, padX + 16, padY + 8, padZ + 16));
            commands.performPrefixedCommand(source, String.format(Locale.ROOT, "fill %d %d %d %d %d %d %s", padX - 80, padY - 1, padZ - 80, padX + 80, padY - 1, padZ + 80, block));
            commands.performPrefixedCommand(source, String.format(Locale.ROOT, "fillbiome %d %d %d %d %d %d minecraft:plains", padX - 24, padY, padZ - 24, padX + 24, padY + 7, padZ + 24));
            commands.performPrefixedCommand(source, "kill @e[type=item]");
            if (index >= 19) LOG.info("Origin fixture y={} floor={} above-negative={}", padY, level.getBlockState(new net.minecraft.core.BlockPos(0, padY - 1, 0)), level.getBlockState(new net.minecraft.core.BlockPos(-17, padY, -17)));
            double cameraX = padX + 0.5 + (index == 17 ? 112 : 0);
            double cameraY = padY + (index == 16 ? 128.0 : index == 17 ? 60.0 : 0.6);
            player.teleportTo(level, cameraX, cameraY, padZ + 0.5, Set.of(), heldYaw, heldPitch, true);
            if (shot - WORLD_FIRST_SHOT == 0)
                commands.performPrefixedCommand(source, String.format(Locale.ROOT, "summon lightning_bolt %d %d %d", padX - 3, padY, padZ + 7));
        });
        return index == 3 ? 12600 : 6000;
    }

    /** Measures complete rendered frames after prepareShot's five-second warmup, excluding captures. */
    private boolean sampleResolutionThroughput(Minecraft client) {
        long now = System.nanoTime();
        if (sampleStartNanos == 0) {
            sampleStartNanos = now;
            sampleStartFrames = renderedFrames;
            return false;
        }
        long elapsed = now - sampleStartNanos;
        if (elapsed < SAMPLE_DURATION_NANOS) return false;
        if (client.options.enableVsync().get() || client.options.framerateLimit().get() != 260
            || !client.getFramerateLimitTracker().getThrottleReason().name().equals("NONE"))
            throw new IllegalStateException("Resolution throughput sample was throttled: "
                + client.getFramerateLimitTracker().getThrottleReason());
        long frames = renderedFrames - sampleStartFrames;
        if (frames < 2) throw new IllegalStateException("No rendered frames during resolution sample");
        double seconds = elapsed / 1_000_000_000.0;
        report.append(String.format(Locale.ROOT,
            shot + " sample requested=%dx; frames=%d; seconds=%.3f; throughputFPS=%.2f; meanFrameMs=%.3f; "
                + "VSync=false; limit=Unlimited; throttle=%s; quality=REAL; clouds=false; animationSpeed=0%n",
            FellesVisualsClient.settings().skyResolutionScale, frames, seconds, frames / seconds,
            elapsed / 1_000_000.0 / frames, client.getFramerateLimitTracker().getThrottleReason()));
        return true;
    }

    private void capture(Minecraft client, String filename) {
        String renderDimensions = shot < SKY_SHOTS ? verifySkyDimensions(client) : "settings screen";
        screenshotPending = true;
        int fps = client.getFps();
        if (Boolean.getBoolean("fellesvisuals.arenaSmoke") && shot >= WORLD_FIRST_SHOT) {
            int index = shot - WORLD_FIRST_SHOT;
            int petals = dev.felle.visuals.pvp.SakuraPetals.activeCount();
            report.append("Arena chunks=").append(dev.felle.visuals.pvp.IronArena.scannedChunkCount()).append('/').append(dev.felle.visuals.pvp.IronArena.loadedChunkCount())
                .append(" floors=").append(dev.felle.visuals.pvp.IronArena.cachedFloorCount()).append('\n');
            report.append("Arena material=").append(FellesVisualsClient.settings().arenaStyle).append(" petals=").append(petals).append('\n');
            if (((index >= 8 && index <= 11) || index == 18) && petals < 1) throw new IllegalStateException("Sakura arena has no active petals");
            if (index == 12 && petals != 0) throw new IllegalStateException("Disabled petals did not clear");
            if (index >= 13 && index <= 17) {
                report.append("Active sky environment=").append(PremiumSkyRenderer.environmentActiveThisFrame()).append('\n');
                if (!PremiumSkyRenderer.environmentActiveThisFrame()) throw new IllegalStateException("Arena reflection sky environment was not rendered");
            }
            if (index == 16 || index == 17) {
                var centerFloor = new net.minecraft.core.BlockPos(padX, padY - 1, padZ);
                if (!client.level.hasChunkAt(centerFloor)) throw new IllegalStateException("Flight test's platform center chunk unloaded");
                boolean cachedFloor = dev.felle.visuals.pvp.IronArena.isFloor(centerFloor);
                report.append("Flight arena center loaded=true cached=").append(cachedFloor)
                    .append(" camera=").append(client.player.position()).append('\n');
                if (!cachedFloor || !dev.felle.visuals.pvp.IronArena.hasFloor())
                    throw new IllegalStateException("Loaded arena disappeared while flying high or distant");
            }
            if (index >= 19 && index <= 24) {
                if (client.level.getChunkSource().getChunkNow(0, 0) == null) throw new IllegalStateException("Origin regression chunk is not loaded");
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                    if (!dev.felle.visuals.pvp.IronArena.isFloor(new net.minecraft.core.BlockPos(x, padY - 1, z)))
                        throw new IllegalStateException("Origin chunk floor missing at " + x + "," + z);
                }
                for (int x : new int[] {-17, -16, -1, 16, 17}) for (int z : new int[] {-17, -16, -1, 16, 17})
                    if (!dev.felle.visuals.pvp.IronArena.isFloor(new net.minecraft.core.BlockPos(x, padY - 1, z)))
                        throw new IllegalStateException("Cross-origin neighboring floor missing at " + x + "," + z + " actual=" + client.level.getBlockState(new net.minecraft.core.BlockPos(x, padY - 1, z)));
                if (!PremiumSkyRenderer.environmentActiveThisFrame()) throw new IllegalStateException("Planar reflection not active");
                var target = client.gameRenderer.mainRenderTarget();
                int scale = FellesVisualsClient.settings().arenaReflectionQuality;
                int rw = PremiumSkyRenderer.environmentWidth(), rh = PremiumSkyRenderer.environmentHeight();
                if (rw != target.width * scale || rh != target.height * scale)
                    throw new IllegalStateException("Reflection resolution mismatch " + rw + "x" + rh + " requested " + scale + "x");
                if (index == 20 && petals < 3500) throw new IllegalStateException("Full petal slider is not a dense shower: " + petals);
                report.append("Origin chunk: all256 tops +25 negative/border probes covered; reflection=").append(rw).append('x').append(rh).append('\n');
            }
            if (index == 10 || index == 11) {
                var ground = client.player.blockPosition().below();
                if (!dev.felle.visuals.pvp.IronArena.isFloor(ground)) throw new IllegalStateException("Selected/all-block stone floor not detected");
            }
        }
        if (shot >= WORLD_FIRST_SHOT) report.append(String.format(Locale.ROOT, "%s arenaPresence=%.2f fogEnd=%.1f wet=%.2f snow=%.2f%n", filename,
            dev.felle.visuals.pvp.IronArena.presence(), dev.felle.visuals.surface.SurfaceMemory.lastFogEnd(),
            dev.felle.visuals.surface.SurfaceMemory.wetness(), dev.felle.visuals.weather.WeatherController.snowfall()));
        LOG.info("Capturing {} at {} cached FPS, sky active={}, {}", filename, fps,
            PremiumSkyRenderer.active(), renderDimensions);
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1, message ->
            client.execute(() -> {
                try {
                    var file = client.gameDirectory.toPath().resolve("screenshots").resolve(filename);
                    if (!Files.isRegularFile(file) || Files.size(file) == 0) {
                        fail(client, "Screenshot failed: " + message.getString(), null);
                        return;
                    }
                    report.append(file.toAbsolutePath()).append("; cachedFPS=").append(fps).append("; ")
                        .append(renderDimensions).append("; ")
                        .append(message.getString()).append('\n');
                    if (shot == WORLD_FIRST_SHOT + 22) {
                        var previous = client.gameDirectory.toPath().resolve("screenshots").resolve(filename(WORLD_FIRST_SHOT + 21));
                        if (Files.isRegularFile(previous)) {
                            ImageDifference water = difference(previous, file, 0.5);
                            report.append("Dark water animation with frozen sky: ").append(water).append('\n');
                            if (water.changedOverOneRatio() < 0.02) throw new IllegalStateException("Dark water does not visibly move");
                        }
                    }
                    if (shot == WORLD_FIRST_SHOT + 14) {
                        ImageDifference reflectedClouds = difference(client.gameDirectory.toPath().resolve("screenshots").resolve(filename(WORLD_FIRST_SHOT + 13)), file, 0.5);
                        report.append("Arena reflected clouds on/off lower-half comparison: ").append(reflectedClouds).append('\n');
                        if (reflectedClouds.changedOverOneRatio() < 0.02 || reflectedClouds.meanChannelDelta() < 0.5)
                            throw new IllegalStateException("Cloud toggle did not visibly change the reflected sky");
                    }
                    captured++;
                    shot++;
                    screenshotPending = false;
                    if (shot < SKY_SHOTS) prepareShot(client);
                    else wait = 40;
                } catch (Exception error) { fail(client, "Could not verify screenshot file", error); }
            }));
    }

    private String verifySkyDimensions(Minecraft client) {
        var target = client.gameRenderer.mainRenderTarget();
        int requested = FellesVisualsClient.settings().skyResolutionScale;
        int effective = PremiumSkyRenderer.effectiveResolutionScale();
        int width = PremiumSkyRenderer.effectiveRenderWidth();
        int height = PremiumSkyRenderer.effectiveRenderHeight();
        // The current shader samples high-frequency features within each native framebuffer pixel.
        int expected = dev.felle.visuals.sky.SkyRenderDimensions.nativeSamples(target.width, target.height, requested).scale();
        if (effective != expected || width != target.width || height != target.height)
            throw new IllegalStateException("Incorrect sky framebuffer or sample scale: requested="
                + requested + ", effective=" + effective + ", sky=" + width + "x" + height
                + ", output=" + target.width + "x" + target.height);
        if (shot >= RESOLUTION_FIRST_SHOT && shot < STORM_FIRST_SHOT) {
            if (target.width != 1600 || target.height != 900)
                throw new IllegalStateException("Resolution comparison requires 1600x900 output");
            capturedResolutionScales[shot - RESOLUTION_FIRST_SHOT] = effective;
        }
        return "output=" + target.width + "x" + target.height + "; requestedScale=" + requested
            + "; effectiveScale=" + effective + "; skyTarget=" + width + "x" + height
            + "; fallback=" + (effective < requested);
    }

    private void fail(Minecraft client, String reason, Throwable error) {
        finished = true;
        restoreSettings(client);
        LOG.error("SMOKE FAIL: " + reason, error);
        try { Files.writeString(client.gameDirectory.toPath().resolve("fellesvisuals-smoke-" + runId + ".txt"), report + "FAIL: " + reason + "\n"); }
        catch (Exception writeError) { LOG.error("Could not save failure report", writeError); }
        client.stop();
    }

    private String filename(int index) {
        String label;
        if (index < 6) {
            label = SkyStyle.values()[index / 2].name().toLowerCase(Locale.ROOT)
                + (index % 2 == 0 ? "-day" : "-night");
        } else label = EXTRA_SHOTS[index - 6];
        return "fellesvisuals-" + runId + "-" + label + ".png";
    }

    private void comparePairs(Minecraft client) throws Exception {
        Path screenshots = client.gameDirectory.toPath().resolve("screenshots");
        ImageDifference bob = difference(screenshots.resolve(filename(12)), screenshots.resolve(filename(13)));
        report.append("Walking bob comparison: ").append(bob).append('\n');
        // Both images look almost straight up, with a frozen sky and exactly the same clean camera.
        // The development mixin changes real GameRenderer bob state only; the sky must stay still.
        if (bob.changedOverOneRatio > 0.00001 || bob.meanChannelDelta > 0.01)
            throw new IllegalStateException("Walking bob moved the frozen sky: " + bob);
        ImageDifference moon = difference(screenshots.resolve(filename(8)), screenshots.resolve(filename(16)));
        report.append("Moon toggle comparison: ").append(moon).append('\n');
        if (moon.changedOverOneRatio < 0.0005) throw new IllegalStateException("Moon off did not remove the moon: " + moon);
        ImageDifference clouds = difference(screenshots.resolve(filename(10)), screenshots.resolve(filename(11)));
        report.append("Cloud toggle comparison: ").append(clouds).append('\n');
        if (clouds.changedOverOneRatio < 0.001)
            throw new IllegalStateException("Cloud toggle did not visibly change the sky: " + clouds);
        for (int pair = 0; pair < 2; pair++) {
            ImageDifference resolution = difference(screenshots.resolve(filename(RESOLUTION_FIRST_SHOT + pair)),
                screenshots.resolve(filename(RESOLUTION_FIRST_SHOT + pair + 1)));
            report.append("Resolution comparison effective ").append(capturedResolutionScales[pair])
                .append("x vs ").append(capturedResolutionScales[pair + 1]).append("x: ")
                .append(resolution).append('\n');
            if (capturedResolutionScales[pair] != capturedResolutionScales[pair + 1]
                && resolution.maxDelta == 0)
                throw new IllegalStateException("Changing the effective sky resolution did not change the image");
        }
    }

    private static ImageDifference difference(Path first, Path second) throws Exception {
        return difference(first, second, 0.0);
    }

    private static ImageDifference difference(Path first, Path second, double startHeightRatio) throws Exception {
        try (var inputA = Files.newInputStream(first); var inputB = Files.newInputStream(second);
             var a = NativeImage.read(inputA); var b = NativeImage.read(inputB)) {
            if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight())
                throw new IllegalStateException("Comparison image dimensions differ");
            int maxDelta = 0;
            long changed = 0, changedOverOne = 0, absoluteDelta = 0;
            int startY = (int) (a.getHeight() * startHeightRatio);
            long pixels = (long) a.getWidth() * (a.getHeight() - startY);
            for (int y = startY; y < a.getHeight(); y++) {
                for (int x = 0; x < a.getWidth(); x++) {
                    int pixelA = a.getPixel(x, y), pixelB = b.getPixel(x, y), pixelDelta = 0;
                    for (int shift = 0; shift <= 16; shift += 8) {
                        int delta = Math.abs(((pixelA >>> shift) & 255) - ((pixelB >>> shift) & 255));
                        pixelDelta = Math.max(pixelDelta, delta);
                        absoluteDelta += delta;
                    }
                    maxDelta = Math.max(maxDelta, pixelDelta);
                    if (pixelDelta > 0) changed++;
                    if (pixelDelta > 1) changedOverOne++;
                }
            }
            return new ImageDifference(maxDelta, (double) changed / pixels,
                (double) changedOverOne / pixels, (double) absoluteDelta / (pixels * 3));
        }
    }

    private record ImageDifference(int maxDelta, double changedRatio, double changedOverOneRatio, double meanChannelDelta) {}

    private void rememberSettings(Minecraft client) {
        originalSettings = new SkySettings();
        copySettings(FellesVisualsClient.settings(), originalSettings);
        // Sky shots run without a custom cape; the cape stage turns one on.
        FellesVisualsClient.settings().capeEnabled = false;
        FellesVisualsClient.settings().capeName = "";
        originalBobView = client.options.bobView().get();
        originalVsync = client.options.enableVsync().get();
        originalPauseOnLostFocus = client.options.pauseOnLostFocus;
        originalHudHidden = client.gui.hud.isHidden();
        originalRenderDistance = client.options.renderDistance().get();
        originalFramerate = client.options.framerateLimit().get();
        originalGuiScale = client.options.guiScale().get();
        originalFov = client.options.fov().get();
    }

    private void restoreSettings(Minecraft client) {
        if (arenaSavedTheme != null) AtmosphereThemes.restore(arenaSavedTheme);
        bobOverride = false;
        maximumBob = false;
        if (originalSettings == null) return;
        if (themesOnly) {
            if (originalCamera != null) client.options.setCameraType(originalCamera);
            try {
                if (originalTheme != null) dev.felle.visuals.theme.AtmosphereThemes.select(originalTheme);
                if (themeConfig != null) restoreFile(themeConfig, savedThemeFile);
                if (visualConfig != null) restoreFile(visualConfig, savedVisualFile);
            } catch (Exception e) { LOG.error("Could not restore theme smoke settings", e); }
        }
        copySettings(originalSettings, FellesVisualsClient.settings());
        if (hdrOnly) {
            var hdr = dev.felle.visuals.hdr.HdrSettings.CONFIG;
            hdr.enabled = hdrWasEnabled; hdr.exposure = hdrExposure; hdr.highlights = hdrHighlights; hdr.bloomReduction = hdrBloom;
            var s = FellesVisualsClient.settings(); s.ambience = hdrSavedAmbience; s.bloom = hdrSavedBloom; s.bloomStrength = hdrSavedBloomStrength;
            if (originalCamera != null) client.options.setCameraType(originalCamera);
        }
        if (reflectionOnly) {
            dev.felle.visuals.pvp.EntityReflections.debugDisable = false;
            if (puddleFixtureConfigured) dev.felle.visuals.surface.SurfaceMemory.forceWetness(0f);
            if (originalCamera != null) client.options.setCameraType(originalCamera);
        }
        if (cosmeticsOnly) {
            var s = FellesVisualsClient.settings();
            s.wingsEnabled = savedWings; s.bandanaEnabled = savedBandana;
            s.wingsColor = savedWingsColor; s.bandanaColor = savedBandanaColor;
            s.wingsPattern = savedWingsPattern; s.bandanaPattern = savedBandanaPattern;
            s.wingsAura = savedWingsAura; s.bandanaAura = savedBandanaAura;
            if (originalCamera != null) client.options.setCameraType(originalCamera);
        }
        client.options.bobView().set(originalBobView);
        client.options.enableVsync().set(originalVsync);
        client.options.pauseOnLostFocus = originalPauseOnLostFocus;
        client.options.renderDistance().set(originalRenderDistance);
        client.options.framerateLimit().set(originalFramerate);
        client.options.guiScale().set(originalGuiScale);
        client.options.fov().set(originalFov);
        if (client.gui.hud.isHidden() != originalHudHidden) client.gui.hud.toggle();
        // The settings screen saves on removal; restore first so QA values are not persisted.
        if (client.gui.screen() instanceof dev.felle.visuals.ui.FellesHubScreen) client.gui.setScreen(null);
    }

    private static void copySettings(SkySettings from, SkySettings to) {
        to.enabled = from.enabled;
        to.style = from.style;
        to.quality = from.quality;
        to.brightness = from.brightness;
        to.cloudsEnabled = from.cloudsEnabled;
        to.cloudCoverage = from.cloudCoverage;
        to.animationSpeed = from.animationSpeed;
        to.showMoon = from.showMoon;
        to.fixedTime = from.fixedTime;
        to.weather = from.weather;
        to.auroraColor = from.auroraColor;
        to.premiumPrecipitation = from.premiumPrecipitation;
        to.skyResolutionScale = from.skyResolutionScale;
        to.arenaBlock = from.arenaBlock; to.arenaAllBlocks = from.arenaAllBlocks;
        to.arenaBlocks = new java.util.ArrayList<>(from.arenaBlocks);
        to.arenaTint = from.arenaTint; to.arenaTintStrength = from.arenaTintStrength;
        to.arenaReflectionStrength = from.arenaReflectionStrength; to.arenaReflectEntities = from.arenaReflectEntities;
        to.ambience = from.ambience;
        to.arenaPetals = from.arenaPetals; to.arenaPetalDensity = from.arenaPetalDensity; to.arenaMotion = from.arenaMotion;
        to.arenaReflectionQuality = from.arenaReflectionQuality;
        to.arenaStyle = from.arenaStyle; to.ironArena = from.ironArena; to.arenaFog = from.arenaFog;
        to.capeEnabled = from.capeEnabled; to.capeName = from.capeName; to.capeElytra = from.capeElytra; to.capeAnimate = from.capeAnimate;
        to.neutralRainSplashes = from.neutralRainSplashes;
        to.rainStreakWidth = from.rainStreakWidth; to.rainStreakOpacity = from.rainStreakOpacity;
        to.surfaceMemory = from.surfaceMemory; to.puddles = from.puddles; to.windStrength = from.windStrength;
        to.puddleCoverage = from.puddleCoverage; to.puddleReflection = from.puddleReflection; to.puddleRipples = from.puddleRipples;
    }
}
