package dev.felle.visuals.weatherqa;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.CapeManager;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import dev.felle.visuals.surface.SurfaceMemory;
import dev.felle.visuals.weather.WeatherMode;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import javax.imageio.ImageIO;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** A separate development client/world; never registered in the distributable mod. */
public final class ClothWeatherSmokeClient implements ClientModInitializer {
    private static final String[] SHOTS = {"rain-puddles", "storm-clouds", "snow-falling", "blizzard-clouds-off", "snow-shelter",
        "cape-idle", "cape-walk", "cape-stop", "cape-turn", "cape-jump", "weather-controls", "cosmetics-catalog",
        "puddles-clear-reflection", "puddles-off-reference", "storm-ceiling-depth", "taiga-snow", "taiga-blizzard"};
    private final String runId = Long.toString(System.currentTimeMillis());
    private final StringBuilder report = new StringBuilder("Isolated cloth/weather runtime verification\nScripted player input and preconditioned wetness.\n");
    private SkySettings saved;
    private int ticks, wait, stage, stageTicks, x, y, z;
    private boolean created, positioned, pending, finished;
    private volatile boolean fixtureReady;
    private CameraType camera;

    @Override public void onInitializeClient() {
        if (!Boolean.getBoolean("fellesvisuals.clothWeatherSmoke")) return;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (finished) return;
            try { tick(client); }
            catch (Exception error) { finish(client, error); }
        });
    }

    private void tick(Minecraft client) throws Exception {
        if (++ticks > 5000) throw new IllegalStateException("Weather QA timed out");
        if (!created) {
            var screen = client.gui.screen();
            if (client.gui.overlay() != null) return;
            if (!(screen instanceof TitleScreen || screen instanceof dev.felle.visuals.menu.FellesTitleScreen)) {
                if (screen != null && screen.getClass().getSimpleName().contains("Onboarding")) client.gui.setScreen(new TitleScreen());
                return;
            }
            created = true;
            saved = new SkySettings();
            copy(FellesVisualsClient.settings(), saved);
            camera = client.options.getCameraType();
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(6);
            client.options.framerateLimit().set(120);
            client.options.enableVsync().set(false);
            client.options.guiScale().set(2);
            client.options.fov().set(65);
            var settings = new LevelSettings("Weather QA " + runId, GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
            client.createWorldOpenFlows().createFreshLevel("Weather-QA-" + runId, settings,
                new WorldOptions(723155283L, false, false), WorldPresets::createNormalWorldDimensions, client.gui.screen());
            wait = 160;
            return;
        }
        if (client.level == null || client.player == null || client.getSingleplayerServer() == null) return;
        client.getFramerateLimitTracker().onInputReceived();
        if (wait-- > 0 || pending) return;
        if (!positioned) {
            positioned = true;
            client.gui.setScreen(null);
            if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            x = client.player.blockPosition().getX(); z = client.player.blockPosition().getZ();
            y = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 12;
            var server = client.getSingleplayerServer();
            var id = client.player.getUUID();
            server.execute(() -> {
                try {
                    var source = server.createCommandSourceStack().withSuppressedOutput();
                    server.getCommands().performPrefixedCommand(source, "fill " + (x-24)+" "+y+" "+(z-24)+" "+(x+24)+" "+y+" "+(z+24)+" minecraft:stone");
                    server.getCommands().performPrefixedCommand(source, "fill " + (x-24)+" "+(y+1)+" "+(z-24)+" "+(x+24)+" "+(y+8)+" "+(z+24)+" minecraft:air");
                    server.getCommands().performPrefixedCommand(source, "fill " + (x-10)+" "+y+" "+(z-24)+" "+(x-7)+" "+y+" "+(z+24)+" minecraft:oak_planks");
                    server.getCommands().performPrefixedCommand(source, "fill " + (x+9)+" "+(y+5)+" "+(z-4)+" "+(x+17)+" "+(y+5)+" "+(z+4)+" minecraft:stone");
                    server.getCommands().performPrefixedCommand(source, "time set 6000");
                    server.getCommands().performPrefixedCommand(source, "time pause");
                    server.getCommands().performPrefixedCommand(source, "weather clear");
                    var player = server.getPlayerList().getPlayer(id);
                    player.teleportTo(server.overworld(), x+.5, y+1, z+.5, Set.of(), 45, 12, true);
                    fixtureReady = true;
                } catch (RuntimeException error) { report.append("Fixture error: ").append(error).append('\n'); }
            });
            var s = FellesVisualsClient.settings();
            s.enabled = true; s.quality = dev.felle.visuals.SkyQuality.HIGH; s.skyResolutionScale = 1;
            s.fixedTime = false; s.cloudsEnabled = true; s.cloudCoverage = .85f;
            s.ironArena = false; s.ambience = false; s.coloredLights = false; s.dynamicLights = false;
            s.surfaceMemory = true; s.puddles = true; s.stormCloudDepth = 1;
            s.weather = WeatherMode.RAIN; s.windStrength = .35f; s.premiumPrecipitation = true;
            s.puddleCoverage = .8f; s.surfaceFillSpeed = 4;
            wait = 120;
            return;
        }
        if (!fixtureReady) return;
        if (stage >= SHOTS.length) { finish(client, null); return; }
        if (stageTicks++ == 0) {
            configure(client);
            wait = stage == 10 || stage == 11 ? 25 : stage >= 12 || stage == 2 ? 120 : stage == 7 ? 3 : 60;
            return;
        }
        if (stage >= 5 && stage <= 9) {
            client.player.setSprinting(false);
            client.options.keyUp.setDown(stage == 6);
            if (stage == 8 && stageTicks < 25) { client.player.setYRot(client.player.getYRot()+3); wait = 0; return; }
            if (stage == 9 && stageTicks < 8) { client.options.keyJump.setDown(true); wait = 0; return; }
            client.options.keyJump.setDown(false);
        }
        require(PremiumSkyRenderer.active(), "premium sky active in runtime");
        if (stage == 0) {
            require(SurfaceMemory.hasReflectivePuddles(), "puddle geometry submitted");
            require(PremiumSkyRenderer.environmentActiveThisFrame(), "sky reflection rendered without arena");
        }
        if (stage == 2 || stage == 3 || stage >= 15) {
            var weather = client.gameRenderer.gameRenderState().levelRenderState.weatherRenderState;
            require(!weather.snowColumns.isEmpty() && weather.rainColumns.isEmpty(), "only vanilla snow columns in " + SHOTS[stage]);
        }
        String name = "weather-" + runId + "-" + SHOTS[stage] + ".png";
        report.append(SHOTS[stage]).append(" snowfall=").append(dev.felle.visuals.weather.WeatherController.snowfall())
            .append(" wet=").append(SurfaceMemory.wetness()).append(" fogEnd=").append(SurfaceMemory.lastFogEnd())
            .append(" skyReflection=").append(PremiumSkyRenderer.environmentActiveThisFrame()).append('\n');
        pending = true;
        Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, message -> client.execute(() -> {
            Path file = client.gameDirectory.toPath().resolve("screenshots").resolve(name);
            try {
                require(Files.isRegularFile(file) && Files.size(file)>0, "screenshot saved: " + name);
                report.append(file.toAbsolutePath()).append('\n');
                stage++; stageTicks = 0; pending = false;
            } catch (Exception error) { finish(client, error); }
        }));
    }

    private void configure(Minecraft client) throws Exception {
        var s = FellesVisualsClient.settings();
        if (stage == 0) SurfaceMemory.forceWetness(1);
        if (stage == 1) { s.weather = WeatherMode.THUNDER; client.player.setXRot(-18); }
        if (stage == 2) { s.weather = WeatherMode.SNOW; client.player.setXRot(-8); SurfaceMemory.forceWetness(0); }
        if (stage == 3) { s.weather = WeatherMode.BLIZZARD; s.cloudsEnabled = false; }
        if (stage == 4) {
            var server = client.getSingleplayerServer(); var id = client.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(server.overworld(), x+13.5, y+1, z+.5, Set.of(), 0, -15, true));
        }
        if (stage == 5) {
            s.weather = WeatherMode.CLEAR; s.cloudsEnabled = true; client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            var server = client.getSingleplayerServer(); var id = client.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(server.overworld(), x+.5, y+1, z+.5, Set.of(), 0, 8, true));
            BufferedImage image = new BufferedImage(64,32,BufferedImage.TYPE_INT_ARGB);
            for (int py=0;py<32;py++) for (int px=0;px<64;px++) image.setRGB(px,py,(py%4==0 || px%4==0) ? 0xFFFFDC88 : 0xFF245988);
            ImageIO.write(image,"png",CapeManager.folder().resolve("weather-qa-cape.png").toFile());
            s.capeName="weather-qa-cape.png"; s.capeEnabled=true; s.clothCape=true; CapeManager.reload();
            require(CapeManager.active(), "custom cloth cape loaded");
        }
        if (stage == 7) client.options.keyUp.setDown(false);
        if (stage == 6) client.options.keyUp.setDown(true);
        if (stage == 10 || stage == 11) {
            client.options.keyUp.setDown(false); client.options.keyJump.setDown(false);
            client.options.setCameraType(CameraType.FIRST_PERSON);
            client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(null, stage == 10 ? "weather" : "cosmetics"));
        }
        if (stage == 12) {
            client.gui.setScreen(null);
            client.options.setCameraType(CameraType.FIRST_PERSON);
            s.weather = WeatherMode.CLEAR; s.puddles = true; s.puddleCoverage = .65f; s.puddleReflection = .9f;
            s.cloudCoverage = .65f; s.animationSpeed = 0;
            SurfaceMemory.forceWetness(1);
            var server = client.getSingleplayerServer(); var id = client.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(server.overworld(), x+.5, y+1, z+.5, Set.of(), 45, 14, true));
        }
        if (stage == 13) s.puddles = false;
        if (stage == 14) { s.puddles = true; s.weather = WeatherMode.THUNDER; s.animationSpeed = 1; client.player.setXRot(-25); }
        if (stage == 15) {
            // Snowy taiga on this fixture seed, with snow-covered spruce at several distances.
            var server = client.getSingleplayerServer();
            var id = client.player.getUUID();
            server.execute(() -> {
                var world = server.overworld();
                int tx = -2340, tz = 3069;
                world.getChunk(tx >> 4, tz >> 4);
                int top = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
                server.getPlayerList().getPlayer(id).teleportTo(world, tx + 0.5, top + 1, tz + 0.5, Set.of(), 158, -4, true);
            });
            s.style = dev.felle.visuals.SkyStyle.NATURAL;
            SurfaceMemory.forceWetness(0);
            s.weather = WeatherMode.SNOW;
            s.premiumPrecipitation = false;
            s.weatherMist = true;
            s.mistDistance = 200;
            s.cloudsEnabled = false;
        }
        if (stage == 16) s.weather = WeatherMode.BLIZZARD;
    }

    private void finish(Minecraft client, Throwable error) {
        if (finished) return;
        finished = true;
        report.append(error == null ? "PASS: production render paths and captures completed\n" : "FAIL: " + error + "\n");
        if (error != null) error.printStackTrace();
        try {
            if (saved != null) copy(saved, FellesVisualsClient.settings());
            client.options.keyUp.setDown(false); client.options.keyJump.setDown(false);
            if (camera != null) client.options.setCameraType(camera);
            client.gui.setScreen(null);
            Path path = client.gameDirectory.toPath().toAbsolutePath().getParent()
                .resolve("build/cloth-weather-validation/runtime-"+runId+".txt");
            Files.createDirectories(path.getParent()); Files.writeString(path, report.toString());
        } catch (Exception restoreError) { restoreError.printStackTrace(); }
        client.stop();
    }

    private static void copy(SkySettings from, SkySettings to) throws IllegalAccessException {
        for (var field : SkySettings.class.getFields())
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) field.set(to, field.get(from));
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
