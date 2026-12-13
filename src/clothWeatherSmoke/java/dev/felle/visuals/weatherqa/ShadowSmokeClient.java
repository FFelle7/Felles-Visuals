package dev.felle.visuals.weatherqa;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.lighting.SunShadows;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

public class ShadowSmokeClient implements ClientModInitializer {
    private int tick, stage;
    private boolean created, pending;
    private BlockPos fixture;
    private final ShadowRoutes routes = new ShadowRoutes();
    private static final String[] scenes = {"noon","sunset","leaves","doorway","rain","always-night"};
    private int walkFrame;
    private final ShadowLifecycle lifecycle = new ShadowLifecycle();
    public void onInitializeClient() {
        if (Boolean.getBoolean("fellesvisuals.shadowSmoke"))
            {
                ClientTickEvents.END_CLIENT_TICK.register(this::tick);
                net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(context -> routes.frame());
            }
    }
    private void tick(Minecraft mc) {
        if (!created && mc.gui.screen() != null && mc.gui.overlay() == null) {
            created = true;
            mc.options.pauseOnLostFocus = false;
            mc.options.renderDistance().set(6);
            mc.options.framerateLimit().set(260);
            mc.options.enableVsync().set(false);
            var options = new LevelSettings("Shadow QA", GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL,false,false),true,WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("Shadow-QA-"+System.currentTimeMillis(), options,
                new WorldOptions(723155283L,true,false), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
        }
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || pending) return;
        mc.getFramerateLimitTracker().onInputReceived();
        // A minimised window is capped at 10 fps, which would make the benchmark meaningless.
        try {
            var iconified = com.mojang.blaze3d.platform.Window.class.getDeclaredField("iconified");
            iconified.setAccessible(true);
            iconified.setBoolean(mc.getWindow(),false);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        if (Boolean.getBoolean("fellesvisuals.shadowRoutes")) {
            if (stage == 0) {
                var settings = FellesVisualsClient.settings();
                settings.enabled = settings.fixedTime = false;
                settings.weather = dev.felle.visuals.weather.WeatherMode.CLEAR;
                settings.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.BALANCED;
                command(mc,"time set 3600");
                command(mc,"time pause");
                if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle();
                stage++;
            }
            if (routes.tick(mc)) mc.stop();
            return;
        }
        String restart = System.getProperty("fellesvisuals.shadowRestart","");
        if (!restart.isEmpty()) {
            if (lifecycle.restart(mc,restart)) mc.stop();
            return;
        }
        if (stage >= 1 && Boolean.getBoolean("fellesvisuals.shadowClock")) {
            checkClock(mc);
            return;
        }
        if (stage >= 1 && Boolean.getBoolean("fellesvisuals.shadowTime")) {
            if (sunMotion(mc)) mc.stop();
            return;
        }
        if (stage >= 3 && Boolean.getBoolean("fellesvisuals.shadowLifecycle")) {
            if (lifecycle.tick(mc)) mc.stop();
            return;
        }
        if (stage > 2 * scenes.length) {
            if (walkFrame < 32) {
                if (++tick < 2) return;
                tick = 0;
                double t = walkFrame / 31.0;
                mc.player.snapTo(fixture.getX()+8-4*t,180,fixture.getZ()-9+3*t,31-(float)t*12,12);
                capture(mc, "walk-%02d.png".formatted(walkFrame++));
                return;
            }
            if (routes.tick(mc)) mc.stop();
            return;
        }
        if (stage == 0 && tick == 20 && Boolean.getBoolean("fellesvisuals.shadowTime")) command(mc,"tp @s 3000 180 3000");
        if (++tick < (stage == 0 ? 100 : 45)) return;
        tick = 0;
        if (stage == 0) {
            var s = FellesVisualsClient.settings();
            s.enabled = false; s.betterShadows = false;
            s.shadowQuality = dev.felle.visuals.lighting.ShadowQuality.BALANCED;
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            var pos = mc.player.blockPosition();
            fixture = pos;
            if (!mc.gui.hud.isHidden()) mc.gui.hud.toggle();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var source = player.createCommandSourceStack().withPosition(new net.minecraft.world.phys.Vec3(pos.getX(),180,pos.getZ())).withSuppressedOutput();
                for (String command : new String[]{"fill ~-16 ~-1 ~-16 ~16 ~-1 ~16 smooth_stone","fill ~-6 ~ ~2 ~-2 ~4 ~2 bricks",
                    "fill ~2 ~ ~ ~6 ~ ~ oak_fence","fill ~ ~ ~4 ~ ~4 ~4 oak_log","fill ~-2 ~4 ~2 ~2 ~6 ~6 oak_leaves[persistent=true]",
                    "fill ~-5 ~ ~2 ~-5 ~1 ~2 air","setblock ~-5 ~ ~3 torch",
                    "summon sheep ~3 ~ ~3","time set 6000","time pause","weather clear","tp @s ~8 ~ ~-9 31 12"})
                    server.getCommands().performPrefixedCommand(source,command);
            });
        } else {
            int scene = (stage-1)/2;
            boolean on = stage%2 == 0;
            capture(mc, scenes[scene] + (on ? "-on.png" : "-off.png"));
            if (!on) FellesVisualsClient.settings().betterShadows = true;
            else {
                var settings = FellesVisualsClient.settings();
                if (scene < 4 && !SunShadows.ownsLighting()) throw new IllegalStateException(SunShadows.status());
                settings.betterShadows = false;
                switch (scene) {
                    case 0 -> command(mc,"time set 11200");
                    case 1 -> { command(mc,"time set 3600"); teleport(mc,2,0,0,0,-12); }
                    case 2 -> teleport(mc,-4,0,-3,10,6);
                    case 3 -> settings.weather = dev.felle.visuals.weather.WeatherMode.RAIN;
                    case 4 -> { settings.weather = dev.felle.visuals.weather.WeatherMode.CLEAR; settings.enabled = settings.fixedTime = true; }
                    case 5 -> { settings.enabled = settings.fixedTime = false; settings.betterShadows = true; teleport(mc,8,0,-9,31,12); }
                }
            }
        }
        stage++;
    }

    private float referenceAngle, referenceLight;
    private static final int[] CLOCK_HOURS = {12, 17, 18, 0, 6, 7};

    private void checkClock(Minecraft mc) {
        if (++tick < 40) return;
        tick = 0;
        var settings = FellesVisualsClient.settings();
        int index = (stage - 1) / 3;
        if (index >= CLOCK_HOURS.length) { mc.stop(); return; }
        int hour = CLOCK_HOURS[index];
        int step = (stage - 1) % 3;
        var state = mc.gameRenderer.gameRenderState().levelRenderState.skyRenderState;
        float light = mc.gameRenderer.mainCamera().attributeProbe().getValue(
                net.minecraft.world.attribute.EnvironmentAttributes.SKY_LIGHT_FACTOR, 1f);
        if (step == 0) {
            settings.enabled = settings.betterShadows = settings.showMoon = true;
            settings.style = dev.felle.visuals.SkyStyle.AZURE;
            settings.fixedTime = false;
            command(mc,"time set " + Math.floorMod(hour * 1000 - 6000, 24000));
        } else if (step == 1) {
            referenceAngle = state.sunAngle;
            referenceLight = light;
            command(mc,"time set " + Math.floorMod(hour * 1000 + 6000, 24000));
            settings.skyHour = hour;
            settings.fixedTime = true;
        } else {
            if (Math.cos(referenceAngle - state.sunAngle) < 0.99999 || Math.abs(referenceLight-light) > 0.002f
                    || !SunShadows.receiving()) throw new AssertionError("Locked hour " + hour + ", light "
                    + light + "/" + referenceLight + ", angle " + state.sunAngle + "/" + referenceAngle + ", " + SunShadows.status());
            capture(mc,"locked-"+hour+".png");
            System.out.println("Verified locked hour "+hour+" light "+light+" angle "+state.sunAngle);
        }
        stage++;
    }

    /** Third person far from the world origin with the clock running: the body casts, and nothing flickers. */
    private boolean sunMotion(Minecraft mc) {
        if (++tick == 1) {
            FellesVisualsClient.settings().betterShadows = true;
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            command(mc,"tp @s "+(fixture.getX()+8)+" 180 "+(fixture.getZ()-9)+" 31 12");
            command(mc,"time set 2000");
            command(mc,"time resume");
        }
        if (tick < 100) return false;
        if (!SunShadows.receiving()) throw new IllegalStateException(SunShadows.status());
        if (walkFrame < 24) { capture(mc,"sun-%02d.png".formatted(walkFrame++)); return false; }
        if (walkFrame == 24) {
            walkFrame++;
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            command(mc,"tp @s ~ ~ ~ 90 40");
            tick = 60;
            return false;
        }
        if (walkFrame == 25) { capture(mc,"sun-first-person.png"); walkFrame++; return false; }
        return true;
    }

    private void teleport(Minecraft mc,int x,int y,int z,int yaw,int pitch) {
        command(mc,"tp @s "+(fixture.getX()+x)+" "+(180+y)+" "+(fixture.getZ()+z)+" "+yaw+" "+pitch);
    }

    private void capture(Minecraft mc,String name) {
        pending = true;
        System.out.println("Shadow QA "+name+" "+SunShadows.status());
        Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,message -> mc.execute(() -> pending=false));
    }

    static void command(Minecraft mc,String command) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withSuppressedOutput(),command);
        });
    }
}
