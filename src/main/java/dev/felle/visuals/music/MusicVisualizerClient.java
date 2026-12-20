package dev.felle.visuals.music;

import dev.felle.visuals.music.config.MusicVisualizerConfig;
import dev.felle.visuals.music.lyrics.LrclibClient;
import dev.felle.visuals.music.lyrics.LyricsCache;
import dev.felle.visuals.music.lyrics.LyricsService;
import dev.felle.visuals.music.media.MediaSessionProviders;
import dev.felle.visuals.music.playback.PlaybackSnapshot;
import dev.felle.visuals.music.render.Lyrics3DRenderer;
import dev.felle.visuals.music.render.MusicHudRenderer;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Entry point of the music visualizer. Self-contained: own config file, key category, HUD element and
 * a {@code /fellesvisuals music} sub-command that merges into the existing {@code /fellesvisuals} node.
 */
public final class MusicVisualizerClient implements ClientModInitializer {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir();
    private static final Path CONFIG = CONFIG_DIR.resolve("fellesvisuals-music.json");
    private static final Path LYRICS_CACHE = CONFIG_DIR.resolve("fellesvisuals").resolve("lyrics-cache");
    private static final Lyrics3DRenderer LYRICS_RENDERER = new Lyrics3DRenderer();
    private static final MusicHudRenderer HUD_RENDERER = new MusicHudRenderer();
    private static MusicVisualizerConfig config = new MusicVisualizerConfig();
    private static MusicVisualizerManager manager;
    private static LyricsPreview preview;

    public static void previewLyrics() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level == null) return;
        preview = new LyricsPreview(config, mc.level, System.nanoTime());
        LYRICS_RENDERER.resetAnchor();
        mc.gui.setScreen(null);
    }
    private static boolean started, openRequested, lyricsRenderFailed, hudRenderFailed;

    public static MusicVisualizerConfig config() { return config; }
    public static PlaybackSnapshot snapshot() { return manager == null ? PlaybackSnapshot.EMPTY : manager.snapshot(); }
    public static void applyConfig() {
        if (!started) return;
        if (manager == null && config.enabled) manager = createManager();
        if (manager != null) manager.applyConfig(config);
    }
    public static void saveConfig() { config.save(CONFIG); }
    public static void repositionLyrics() { LYRICS_RENDERER.resetAnchor(); }

    private static MusicVisualizerManager createManager() {
        String agent = userAgent();
        // Both sources use the same lyrics worker. Only a cache miss needs an HTTP client.
        LrclibClient.Transport transport = new LrclibClient.Transport() {
            private LrclibClient.Transport delegate;

            @Override public LrclibClient.Response get(java.net.URI uri) throws java.io.IOException, InterruptedException {
                if (delegate == null) delegate = LrclibClient.jdkTransport(agent);
                return delegate.get(uri);
            }
        };
        LyricsService lyrics = new LyricsService(
                new LrclibClient(transport), new dev.felle.visuals.music.lyrics.NeteaseClient(transport),
                new LyricsCache(LYRICS_CACHE, 64, 500, TimeUnit.HOURS.toMillis(3), System::currentTimeMillis),
                System::currentTimeMillis, Thread::sleep);
        return new MusicVisualizerManager(MediaSessionProviders::create, lyrics, System::currentTimeMillis);
    }

    @Override public void onInitializeClient() {
        config = MusicVisualizerConfig.load(CONFIG);
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            started = true;
            applyConfig();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            started = false;
            if (manager != null) manager.close();
            manager = null;
        });

        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (preview != null && (preview.world != net.minecraft.client.Minecraft.getInstance().level
                    || preview.track.positionAt(System.nanoTime()) >= 12000)) preview = null;
            if (lyricsRenderFailed || (manager == null && preview == null)) return;
            try {
                if (preview != null) LYRICS_RENDERER.render(context, preview.track, preview.settings);
                else LYRICS_RENDERER.render(context, snapshot(), config);
            }
            catch (RuntimeException error) {
                preview = null;
                lyricsRenderFailed = true;
                LOGGER.log(Level.SEVERE, "FellesVisuals 3D lyrics disabled after a rendering error", error);
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("music_hud"), (graphics, deltaTracker) -> {
            if (hudRenderFailed || manager == null && preview == null) return;
            try {
                if (preview != null) HUD_RENDERER.render(graphics, preview.track, null, preview.settings);
                else HUD_RENDERER.render(graphics, snapshot(), manager.artwork(), config);
            }
            catch (RuntimeException error) {
                hudRenderFailed = true;
                LOGGER.log(Level.SEVERE, "FellesVisuals music HUD disabled after a rendering error", error);
            }
        });

        // One keybind for the whole mod: K (FellesVisualsClient) opens the hub; this command jumps to Music.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (preview != null && client.level != preview.world) preview = null;
            if (openRequested) {
                openRequested = false;
                client.gui.setScreen(new dev.felle.visuals.ui.FellesHubScreen(client.gui.screen(), "music"));
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("fellesvisuals").then(ClientCommands.literal("music")
                        .executes(context -> {
                            openRequested = true;
                            return 1;
                        })
                        .then(ClientCommands.literal("status").executes(context -> {
                            PlaybackSnapshot snapshot = snapshot();
                            String track = snapshot.hasTrack()
                                    ? snapshot.track().title() + " — " + snapshot.track().artist() + " (" + snapshot.sourceStatus() + ", timing " + snapshot.timing() + ")"
                                    : snapshot.sourceStatus();
                            context.getSource().sendFeedback(Component.literal("[FellesVisuals] " + track));
                            context.getSource().sendFeedback(Component.literal("[FellesVisuals] Lyrics: " + snapshot.lyrics().status() + " " + snapshot.lyrics().detail()));
                            if (!snapshot.detectedSources().isEmpty())
                                context.getSource().sendFeedback(Component.literal("[FellesVisuals] Detected: " + snapshot.detectedSources()));
                            return 1;
                        })))));
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("fellesvisuals", path); }

    private static String userAgent() {
        String version = FabricLoader.getInstance().getModContainer("fellesvisuals")
                .map(container -> container.getMetadata().getVersion().getFriendlyString()).orElse("dev");
        return "FellesVisuals/" + version + " (Minecraft Fabric mod; music visualizer)";
    }
}
