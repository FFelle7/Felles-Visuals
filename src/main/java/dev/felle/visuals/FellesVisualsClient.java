package dev.felle.visuals;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class FellesVisualsClient implements ClientModInitializer {
    private static SkySettings settings = new SkySettings();
    static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals.json");
    private static boolean openRequested;

    public static SkySettings settings() { return settings; }
    public static void saveSettings() { settings.save(CONFIG); }

    /** Hand the GPU variants to the resource loader before its initial shader compilation. */
    private static void registerVisualPipelines() {
        dev.felle.visuals.lighting.SunShadows.registerPipelines();
        dev.felle.visuals.nativeshader.NativeShaders.registerPipelines();
        PremiumSkyRenderer.registerPipelines();
        dev.felle.visuals.cosmetics.CosmeticPipelines.registerPipelines();
        dev.felle.visuals.pvp.IronArena.registerPipelines();
        dev.felle.visuals.portal.Portals.registerPipelines();
        dev.felle.visuals.ambience.AmbiencePost.registerPipelines();
        dev.felle.visuals.ambience.DimensionAmbience.registerPipelines();
        dev.felle.visuals.ambience.UnderwaterAmbience.registerPipelines();
        dev.felle.visuals.killlab.EntityFx.registerPipelines();
        dev.felle.visuals.pvp.SakuraPetals.registerPipelines();
        dev.felle.visuals.surface.WetReflections.registerPipelines();
        dev.felle.visuals.trim.TrimGlow.registerPipelines();
        dev.felle.visuals.uilab.GlassHud.registerPipelines();
        dev.felle.visuals.weather.PremiumWeatherPipelines.registerPipelines();
        dev.felle.visuals.weather.RainSplashes.registerPipelines();
    }

    private static void resetWorldPasses() {
        dev.felle.visuals.ambience.AmbiencePost.reset();
        dev.felle.visuals.pvp.EntityReflections.reset();
        dev.felle.visuals.nativeshader.NativeShaders.reset();
        dev.felle.visuals.surface.WetReflections.reset();
    }

    private static void resetLevelEffects() {
        dev.felle.visuals.weather.WeatherColumnCache.reset();
        PremiumSkyRenderer.resetLevel();
        WorldEffectClock.reset();
        dev.felle.visuals.ambience.DimensionAmbience.resetLevel();
        dev.felle.visuals.surface.SurfaceMemory.resetLevel();
        dev.felle.visuals.cosmetics.ClothCapeRenderer.resetLevel();
        dev.felle.visuals.pvp.IronArena.resetLevel();
        dev.felle.visuals.killlab.EntityFx.reset();
        resetWorldPasses();
    }

    @Override public void onInitializeClient() {
        settings = SkySettings.load(CONFIG);
        RetiredModules.switchOff(settings);
        registerVisualPipelines();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            RetiredModules.switchOffOthers();
            dev.felle.visuals.cosmetics.CosmeticPipelines.prepareAssets(client);
            client.getTextureManager().getTexture(dev.felle.visuals.ui.Glass.LOGO);
        });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> dev.felle.visuals.nativeshader.NativeShaders.flush());
        dev.felle.visuals.ui.TilePreviews.register();
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                Identifier.fromNamespaceAndPath("fellesvisuals", "premium_sky"),
                (ResourceManagerReloadListener) manager -> {
                    dev.felle.visuals.lighting.SunShadows.reset();
                    PremiumSkyRenderer.reset();
                    dev.felle.visuals.surface.SurfaceMemory.resetResources();
                    resetWorldPasses();
                    EffectGuard.retry();
                });
        // A dimension switch keeps the connection. Disconnect may have no further world render at all.
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
            dev.felle.visuals.lighting.ColorLightField.onLevelChanged(level);
            resetLevelEffects();
            EffectGuard.retry();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            dev.felle.visuals.lighting.ColorLightField.reset();
            dev.felle.visuals.cosmetics.CapeTiles.resetWorn();
            dev.felle.visuals.cosmetics.sync.CosmeticSync.onDisconnect();
            resetLevelEffects();
            EffectGuard.retry();
        }));
        KeyMapping.Category keyCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("fellesvisuals", "general"));
        KeyMapping key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_K,
                keyCategory));
        // Unbound by default; set a key under Controls to flip stretch on and off.
        KeyMapping stretchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.stretch", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), keyCategory));
        ClientTickEvents.END_CLIENT_TICK.register(dev.felle.visuals.lighting.SunShadows::tick);
        ClientTickEvents.END_CLIENT_TICK.register(dev.felle.visuals.weather.WeatherController::tick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> dev.felle.visuals.audio.SoundEqEngine.tick());
        // Radio: unbound by default; set keys under Controls.
        KeyMapping radioToggle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.radio_toggle", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), keyCategory));
        KeyMapping radioNext = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.radio_next", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), keyCategory));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (radioToggle.consumeClick()) dev.felle.visuals.audio.Radio.toggle();
            while (radioNext.consumeClick()) dev.felle.visuals.audio.Radio.next();
            dev.felle.visuals.audio.Radio.tick(client);
        });
        dev.felle.visuals.menu.MenuHooks.register();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
                dev.felle.visuals.lighting.ColorLightField.queueChunk(level, chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
                dev.felle.visuals.lighting.ColorLightField.unloadChunk(level, chunk.getPos().x(), chunk.getPos().z()));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            EffectGuard.ARENA.run(client, dev.felle.visuals.pvp.IronArena::tick);
            EffectGuard.PETALS.run(client, dev.felle.visuals.pvp.SakuraPetals::tick);
            EffectGuard.SURFACES.run(client, dev.felle.visuals.surface.SurfaceMemory::tick);
            EffectGuard.SPLASHES.run(client, dev.felle.visuals.weather.RainSplashes::tick);
            EffectGuard.CAPES.run(client, dev.felle.visuals.cosmetics.CapeManager::tick);
            EffectGuard.SYNC.run(client, dev.felle.visuals.cosmetics.sync.CosmeticSync::tick);
            EffectGuard.KILL_LAB.run(client, dev.felle.visuals.killlab.KillLab::tick);
            EffectGuard.PORTALS.run(client, dev.felle.visuals.portal.PortalSurfaces::tick);
            EffectGuard.TRAVEL.run(client, dev.felle.visuals.portal.PortalTravel::tick);
            EffectGuard.WORLD_COLORS.run(client, dev.felle.visuals.worldcolor.WorldColors::tick);
            EffectGuard.BIOME.run(client, dev.felle.visuals.ambience.BiomeAmbience::tick);
            // World Colours folds its grade into this target. Never feed last tick's grade
            // back into itself if the ambience callback is paused or only partly ran.
            dev.felle.visuals.ambience.AmbiencePost.TARGET.clearGrade();
            EffectGuard.DIMENSION.run(client, dev.felle.visuals.ambience.DimensionAmbience::tick,
                dev.felle.visuals.ambience.AmbiencePost.TARGET::clearGrade);
            EffectGuard.WORLD_COLORS.run(client, ignored -> dev.felle.visuals.worldcolor.WorldColors.grade(dev.felle.visuals.ambience.AmbiencePost.TARGET));
            dev.felle.visuals.lighting.ColorLightField.tick(client);
            EffectGuard.DYNAMIC_LIGHT.run(client, dev.felle.visuals.lighting.DynamicLights::tick);
            dev.felle.visuals.nativeshader.NativeShaders.tick(client);
        });
        // Heat haze and biome grading run once the world is drawn, before the hand and HUD.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
            dev.felle.visuals.weather.WeatherColumnCache.invalidateChunk(chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
            dev.felle.visuals.weather.WeatherColumnCache.invalidateChunk(chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(context -> {
            if (!EffectGuard.WET_REFLECTIONS.run(context, dev.felle.visuals.surface.WetReflections::render,
                    dev.felle.visuals.surface.WetReflections::reset)) return;
            dev.felle.visuals.nativeshader.NativeShaders.renderPost();
            EffectGuard.POST.run(context, dev.felle.visuals.ambience.AmbiencePost::render,
                dev.felle.visuals.ambience.AmbiencePost::reset);
        });
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (!EffectGuard.SPLASHES.run(context, dev.felle.visuals.weather.RainSplashes::render)) return;
            if (!EffectGuard.ARENA.run(context, dev.felle.visuals.pvp.IronArena::render)) return;
            if (!EffectGuard.PETALS.run(context, dev.felle.visuals.pvp.SakuraPetals::render)) return;
            if (!EffectGuard.SURFACES.run(context, dev.felle.visuals.surface.SurfaceMemory::render)) return;
            if (!EffectGuard.KILL_LAB.run(context, dev.felle.visuals.killlab.KillLab::render)) return;
            if (!EffectGuard.PORTALS.run(context, dev.felle.visuals.portal.PortalSurfaces::render)) return;
            if (!EffectGuard.CAPES.run(context, ignored -> dev.felle.visuals.cosmetics.CapeManager.frame())) return;
            EffectGuard.DIMENSION.run(context, dev.felle.visuals.ambience.DimensionAmbience::render);
        });
        // HUD widgets: Right Control opens the editor (Right Shift is Lunar's own menu); hiding them has no key by default.
        KeyMapping hudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.hud_editor", InputConstants.Type.KEYBOARD, InputConstants.KEY_RCONTROL, keyCategory));
        KeyMapping hudHideKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.fellesvisuals.hud_hide", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), keyCategory));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (hudKey.consumeClick()) client.gui.setScreen(new dev.felle.visuals.uilab.hud.HudEditorScreen(client.gui.screen()));
            while (hudHideKey.consumeClick()) dev.felle.visuals.uilab.hud.HudRuntime.toggleHidden();
            dev.felle.visuals.uilab.hud.HudRuntime.tick(client);
        });
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) dev.felle.visuals.uilab.hud.HudData.INSTANCE.attacked(player, entity);
            return net.minecraft.world.InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.attachElementBefore(
                net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("fellesvisuals", "hud_widgets"),
                (graphics, deltaTracker) -> dev.felle.visuals.uilab.hud.HudRuntime.extract(graphics));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.consumeClick()) openRequested = true;
            while (stretchKey.consumeClick()) dev.felle.visuals.stretch.Stretch.toggle();
            dev.felle.visuals.stretch.Stretch.refreshNative();
            if (openRequested) {
                openRequested = false;
                client.gui.setScreen(dev.felle.visuals.ui.FellesHubScreen.open(client.gui.screen()));
            }
        });
        // Arriving through a portal: its tunnel clears from the middle of the screen out.
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.attachElementBefore(
                net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("fellesvisuals", "portal_arrival"),
                (graphics, deltaTracker) -> dev.felle.visuals.portal.PortalTravel.hud(graphics));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("fellesvisuals").executes(context -> {
                    openRequested = true;
                    return 1;
                })));
    }
}



