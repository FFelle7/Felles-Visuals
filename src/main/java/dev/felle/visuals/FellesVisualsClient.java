package dev.felle.visuals;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals.json");
    private static boolean openRequested;

    public static SkySettings settings() { return settings; }
    public static void saveSettings() { settings.save(CONFIG); }

    private static boolean worldEffectsFailed;

    /** A bug in IronArena or surface memory switches those effects off instead of crashing the game. */
    private static void disableWorldEffects(RuntimeException error) {
        worldEffectsFailed = true;
        java.util.logging.Logger.getLogger("FellesVisuals").log(java.util.logging.Level.SEVERE,
                "FellesVisuals IronArena/surface effects disabled after an error", error);
    }

    /** Hand the GPU variants to the resource loader before its initial shader compilation. */
    private static void registerVisualPipelines() {
        dev.felle.visuals.lighting.SunShadows.registerPipelines();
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

    @Override public void onInitializeClient() {
        settings = SkySettings.load(CONFIG);
        RetiredModules.switchOff(settings);
        registerVisualPipelines();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            RetiredModules.switchOffOthers();
            dev.felle.visuals.cosmetics.CosmeticPipelines.prepareAssets(client);
            client.getResourceManager().listResources("textures/gui/glass", id ->
                id.getNamespace().equals("fellesvisuals") && id.getPath().endsWith(".png"))
                .keySet().forEach(client.getTextureManager()::getTexture);
            client.getTextureManager().getTexture(dev.felle.visuals.ui.Glass.LOGO);
        });
        dev.felle.visuals.ui.TilePreviews.register();
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                Identifier.fromNamespaceAndPath("fellesvisuals", "premium_sky"),
                (ResourceManagerReloadListener) manager -> {
                    dev.felle.visuals.lighting.SunShadows.reset();
                    PremiumSkyRenderer.reset();
                    dev.felle.visuals.surface.SurfaceMemory.resetResources();
                    dev.felle.visuals.pvp.EntityReflections.reset();
                    dev.felle.visuals.surface.WetReflections.reset();
                });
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
        dev.felle.visuals.menu.MenuHooks.register();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
                dev.felle.visuals.lighting.ColorLightField.queueChunk(level, chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
                dev.felle.visuals.lighting.ColorLightField.unloadChunk(chunk.getPos().x(), chunk.getPos().z()));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!worldEffectsFailed) try {
                dev.felle.visuals.pvp.IronArena.tick(client);
                dev.felle.visuals.pvp.SakuraPetals.tick(client);
                dev.felle.visuals.surface.SurfaceMemory.tick(client);
                dev.felle.visuals.weather.RainSplashes.tick(client);
                dev.felle.visuals.cosmetics.CapeManager.tick(client);
                dev.felle.visuals.cosmetics.sync.CosmeticSync.tick(client);
                dev.felle.visuals.killlab.KillLab.tick(client);
                dev.felle.visuals.portal.PortalSurfaces.tick(client);
                dev.felle.visuals.portal.PortalTravel.tick(client);
                dev.felle.visuals.worldcolor.WorldColors.tick(client);
                dev.felle.visuals.ambience.BiomeAmbience.tick(client);
                dev.felle.visuals.ambience.DimensionAmbience.tick(client);
                dev.felle.visuals.worldcolor.WorldColors.grade(dev.felle.visuals.ambience.AmbiencePost.TARGET);
                dev.felle.visuals.lighting.ColorLightField.tick(client);
                dev.felle.visuals.lighting.DynamicLights.tick(client);
            } catch (RuntimeException error) { disableWorldEffects(error); }
        });
        // Heat haze and biome grading run once the world is drawn, before the hand and HUD.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
            dev.felle.visuals.weather.WeatherColumnCache.invalidateChunk(chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
            dev.felle.visuals.weather.WeatherColumnCache.invalidateChunk(chunk.getPos().x(), chunk.getPos().z()));
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(context -> {
            if (!worldEffectsFailed) try {
                dev.felle.visuals.surface.WetReflections.render(context);
                dev.felle.visuals.ambience.AmbiencePost.render(context);
            } catch (RuntimeException error) { disableWorldEffects(error); }
        });
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            dev.felle.visuals.weather.RainSplashes.render(context);
            if (!worldEffectsFailed) try {
                dev.felle.visuals.pvp.IronArena.render(context);
                dev.felle.visuals.pvp.SakuraPetals.render(context);
                dev.felle.visuals.surface.SurfaceMemory.render(context);
                dev.felle.visuals.killlab.KillLab.render(context);
                dev.felle.visuals.portal.PortalSurfaces.render(context);
                dev.felle.visuals.cosmetics.CapeManager.frame();
                dev.felle.visuals.ambience.DimensionAmbience.render(context);
            } catch (RuntimeException error) { disableWorldEffects(error); }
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



