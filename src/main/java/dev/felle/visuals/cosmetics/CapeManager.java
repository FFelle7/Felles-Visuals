package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * Client-only custom capes from images in {@code config/fellesvisuals/capes}: real cape layouts are used as
 * drawn, any other picture is stretched onto the cape, and GIFs can play on loop. The selected one replaces
 * your cape (and elytra) in your own view only; nothing is sent to servers.
 */
public final class CapeManager {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "cape/selected");
    private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("capes");
    private static final List<String> INCLUDED_CAPES = CosmeticCatalog.bundledCapes();
    private static final java.util.Set<String> INSTALLED_BUILTINS = new java.util.HashSet<>();
    private static final java.util.Map<String, int[]> SOURCE_DIMENSIONS = new java.util.HashMap<>();
    private static final java.util.Properties PIXELATION = new java.util.Properties();
    private static boolean pixelationLoaded;
    private static boolean pixelationDirty;
    private static long pixelationChangedAt;
    private static CapeImages.Picture sourcePicture;
    private static CapeFormat sourceLayout;
    private static int frameCount;
    private static final Object FRAME_LOCK = new Object();
    private static final java.util.concurrent.ExecutorService FRAME_WORKER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "FellesVisuals cape frames"); thread.setDaemon(true); return thread;
    });
    private static NativeImage preparedFrame;
    private static boolean framePending;
    private static long generation;
    private record PreparedLoad(CapeImages.Picture picture, CapeFormat layout, int count, int[] delays,
                                NativeImage first, String name, boolean animate, float pixelation, String error) {}
    private static PreparedLoad preparedLoad;
    private static String loadingName = "";
    private static boolean loadingAnimate;
    private static boolean loading;

    public static List<String> includedNames() { return INCLUDED_CAPES; }
    public static boolean isIncluded(String name) { return INCLUDED_CAPES.contains(name); }

    private static void loadPixelation() {
        if (pixelationLoaded) return;
        pixelationLoaded = true;
        Path path = folder().resolve("pixelation.properties");
        try (var in = Files.newInputStream(path)) { PIXELATION.load(in); }
        catch (IOException ignored) { }
    }

    /** Other players' pixelation of their synced capes, by file name; never saved. */
    private static final java.util.Map<String, Float> SYNCED_PIXELATION = new java.util.concurrent.ConcurrentHashMap<>();

    public static void setSyncedPixelation(String name, float amount) {
        if (Float.isFinite(amount)) SYNCED_PIXELATION.put(name, Math.clamp(amount, 0f, 1f));
    }

    public static float pixelation(String name) {
        Float synced = SYNCED_PIXELATION.get(name);
        if (synced != null) return synced;
        loadPixelation();
        try { float value = Float.parseFloat(PIXELATION.getProperty(name, "1"));
            return Float.isFinite(value) ? Math.clamp(value, 0f, 1f) : 1f;
        } catch (NumberFormatException ignored) { return 1f; }
    }

    public static void setPixelation(String name, float amount) {
        loadPixelation();
        if (!Float.isFinite(amount)) return;
        float value = Math.clamp(amount, 0f, 1f);
        if (Math.abs(pixelation(name) - value) < 0.0001f) return;
        PIXELATION.setProperty(name, Float.toString(value));
        try (var out = Files.newOutputStream(folder().resolve("pixelation.properties"))) { PIXELATION.store(out, "Cape pixelation"); }
        catch (IOException error) { LOGGER.log(Level.WARNING, "Could not save cape pixelation", error); }
        if (name.equals(loadedName) || (loading && name.equals(loadingName))) { pixelationDirty = true; pixelationChangedAt = System.currentTimeMillis(); }
    }

    public static String pixelationLabel(String name) {
        int[] cached = SOURCE_DIMENSIONS.get(name);
        if (cached == null && CapeImages.video(name)) SOURCE_DIMENSIONS.put(name, cached = new int[] {CapeImages.VIDEO_WIDTH, CapeImages.VIDEO_HEIGHT});
        if (cached != null) { int[] size = CapeImages.pixelatedDimensions(cached[0], cached[1], pixelation(name));
            return size[0] + "x" + size[1] + (pixelation(name) >= 0.999f ? " (Original)" : ""); }
        try (var input = Files.newInputStream(file(name));
             var stream = javax.imageio.ImageIO.createImageInputStream(input)) {
            var readers = javax.imageio.ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return "Original";
            var reader = readers.next();
            try { reader.setInput(stream, true); int w = reader.getWidth(0), h = reader.getHeight(0);
                if (!name.toLowerCase(Locale.ROOT).endsWith(".gif")) { CapeFormat layout = CapeFormat.classify(w, h); if (layout.valid()) { w = layout.frameWidth(); h = layout.frameHeight(); } }
                SOURCE_DIMENSIONS.put(name, new int[] {w, h});
                int[] size = CapeImages.pixelatedDimensions(w, h, pixelation(name));
                return size[0] + "x" + size[1] + (pixelation(name) >= 0.999f ? " (Original)" : "");
            } finally { reader.dispose(); }
        } catch (IOException | RuntimeException ignored) { return "Original"; }
    }


    private static DynamicTexture texture;
    // Per-frame durations; atlas frames are generated only when needed.
    private static int[] delays = {100};
    private static String loadedName = "", lastError = "", label = "";
    private static boolean loadedAnimate, animated;
    private static float loadedPixelation = 1f;
    private static int frame;
    private static long frameStartedMs;
    private static ClientAsset.ResourceTexture asset;

    private CapeManager() {}

    public static Path folder() {
        try { Files.createDirectories(FOLDER); }
        catch (IOException error) { LOGGER.log(Level.WARNING, "Could not create capes folder", error); }
        return FOLDER;
    }

    /** Bundled capes use their own cache so older user files never shadow the packaged originals. */
    public static synchronized Path file(String name) {
        if (!isIncluded(name)) return folder().resolve(name);
        Path cache = folder().resolve(".bundled").resolve(name);
        // A copy left by an earlier session is reused when it is still the packaged file, size for size.
        if (!INSTALLED_BUILTINS.contains(name) && unpackedMatches(cache, name)) INSTALLED_BUILTINS.add(name);
        if (!INSTALLED_BUILTINS.contains(name)) {
            try {
                Files.createDirectories(cache.getParent());
                try (var source = CapeManager.class.getResourceAsStream("/assets/fellesvisuals/capes/" + name)) {
                    if (source == null) throw new IOException("Missing bundled cape: " + name);
                    Files.copy(source, cache, StandardCopyOption.REPLACE_EXISTING);
                }
                INSTALLED_BUILTINS.add(name);
            } catch (IOException error) { LOGGER.log(Level.WARNING, "Could not cache bundled cape " + name, error); }
        }
        return cache;
    }

    /** Whether the unpacked copy of a bundled cape is as long as the packaged one; any doubt means unpack again. */
    private static boolean unpackedMatches(Path cache, String name) {
        try {
            var packaged = CapeManager.class.getResource("/assets/fellesvisuals/capes/" + name);
            if (packaged == null || !Files.isRegularFile(cache)) return false;
            long length = packaged.openConnection().getContentLengthLong();
            return length > 0 && Files.size(cache) == length;
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }

    /** Cape image file names in the capes folder, sorted. */
    public static List<String> available() {
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder())) {
            files.filter(p -> CapeImages.supported(p.getFileName().toString()))
                    .filter(p -> !CosmeticCatalog.retiredCapeFile(p.getFileName().toString())).forEach(p -> names.add(p.getFileName().toString()));
        } catch (IOException error) { LOGGER.log(Level.WARNING, "Could not list capes", error); }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public static String lastError() { return lastError; }

    /** Artwork format, size or frame count and file name. */
    public static String formatLabel() {
        CosmeticStyle themed = themedStyle();
        if (themed != null) return CosmeticStyle.label(themed) + " themed cape";
        return label.isEmpty() ? "" : label + " - " + loadedName;
    }

    /** True when the selected file is a GIF or a video (the Animate option applies). */
    public static boolean selectedIsGif() {
        return CapeImages.animated(FellesVisualsClient.settings().capeName);
    }

    /** True when the selected cape is a video. */
    public static boolean selectedIsVideo() {
        return CapeImages.video(FellesVisualsClient.settings().capeName);
    }

    public static boolean active() { return active(FellesVisualsClient.settings()); }

    /** Whether a cape is worn with these settings; the player's own settings use the loaded image, a preview loads its own. */
    public static boolean active(SkySettings s) {
        if (SkyCollection.privateStyle(s.capeTheme) && !SkyCollection.allowed()) return false;
        if (!s.capeEnabled || s.hideCapes || CosmeticCatalog.retiredCapeTheme(s.capeTheme) || CosmeticCatalog.concealedCape(s)
                || (s.capeTheme.isEmpty() && CosmeticCatalog.retiredCapeFile(s.capeName))) return false;
        if (!s.capeTheme.isEmpty()) return true;
        return s == FellesVisualsClient.settings() ? asset != null && loadedName.equals(s.capeName) : !s.capeName.isEmpty();
    }

    /** Themed capes are drawn by the cosmetic shader; their "texture" is a plain white marker the cape layer recognises. */
    private static final Identifier THEMED = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/cosmetics/wings_white.png");
    private static final ClientAsset.ResourceTexture THEMED_ASSET = new ClientAsset.ResourceTexture(THEMED, THEMED);

    /** Stands for "Minecraft's own elytra" on a skin, so the elytra does not fall back to the cape's texture. */
    private static final Identifier PLAIN_ELYTRA = Identifier.fromNamespaceAndPath("fellesvisuals", "elytra/plain");
    private static final ClientAsset.ResourceTexture PLAIN_ELYTRA_ASSET = new ClientAsset.ResourceTexture(PLAIN_ELYTRA, PLAIN_ELYTRA);

    /**
     * The texture the vanilla wings layer should use: markers become null, which is Minecraft's own elytra texture.
     * A shader cape's elytra is drawn by {@link ThemedElytra} before this is asked, so the white marker never shows.
     */
    public static Identifier elytraTexture(Identifier chosen) {
        return PLAIN_ELYTRA.equals(chosen) || THEMED.equals(chosen) ? null : chosen;
    }

    /** The selected themed cape's style, or null when the cape is a custom image. */
    public static CosmeticStyle themedStyle() {
        String theme = FellesVisualsClient.settings().capeTheme;
        return theme.isEmpty() ? null : CosmeticStyle.of(theme);
    }

    /** The style to draw a cape texture with, or null for an ordinary textured cape. */
    public static CosmeticStyle themedStyle(Identifier texture) { return themedStyle(texture, FellesVisualsClient.settings()); }

    /** As above, for the given settings (a preview may wear a different themed cape). */
    public static CosmeticStyle themedStyle(Identifier texture, SkySettings s) {
        return THEMED.equals(texture) && !s.capeTheme.isEmpty() ? CosmeticStyle.of(s.capeTheme) : null;
    }

    /** Copies an image into the capes folder after checking it can be read, selects it, and returns an error or "". */
    public static String importFile(Path source) {
        String name = source.getFileName().toString();
        if (!CapeImages.supported(name)) return lastError = "Use a PNG, JPG, BMP or GIF image, or an MP4, WEBM, MOV or MKV video";
        try {
            // A video is checked when it loads, off the render thread: decoding it here could freeze the game.
            if (CapeImages.video(name)) {
                if (Files.size(source) > CapeImages.MAX_VIDEO_BYTES) throw new IOException("Videos can be at most 1 GB");
            } else CapeImages.read(source);
        } catch (IOException | RuntimeException error) {
            return lastError = "Could not read that file" + (error.getMessage() == null ? "" : ": " + error.getMessage());
        }
        try {
            String safeName = name.replaceAll("[^A-Za-z0-9._ -]", "_");
            // The old built-in name is also reserved so legacy selection migration stays unambiguous.
            if (isIncluded(safeName) || CosmeticCatalog.retiredCapeFile(safeName) || safeName.equals("Snow Leopard.png")) {
                int dot = safeName.lastIndexOf('.');
                String stem = dot < 0 ? safeName : safeName.substring(0, dot), ext = dot < 0 ? "" : safeName.substring(dot);
                safeName = stem + " (custom)" + ext;
                int suffix = 2;
                while (Files.exists(folder().resolve(safeName))) safeName = stem + " (custom " + suffix++ + ")" + ext;
            }
            Path target = folder().resolve(safeName);
            if (!target.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize()))
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            var settings = FellesVisualsClient.settings();
            SOURCE_DIMENSIONS.remove(target.getFileName().toString());
            settings.capeName = target.getFileName().toString();
            settings.capeTheme = "";
            settings.wearOnBack(CosmeticCategory.CAPE);
            lastError = "";
            reload();
            return lastError;
        } catch (IOException error) {
            return lastError = "Could not copy the file into the capes folder";
        }
    }

    /** Opens the native image picker. */
    public static void pickFile() {
        dev.felle.visuals.FileDialogs.open("Images and videos", "png;jpg;jpeg;gif;bmp;mp4;webm;mov;mkv;m4v", folder(), false,
                paths -> importFile(paths.getFirst()), CapeManager::openFolder);
    }

    public static void openFolder() {
        com.mojang.blaze3d.Blaze3D.openPath(folder());
    }

    /** Loads the selected cape (or clears it). Safe to call any time on the render thread. */
    public static void reload() {
        var settings = FellesVisualsClient.settings();
        // Earlier versions bundled Mojang's capes under this prefix. Without a file, wear the account's own cape.
        if (settings.capeName.startsWith("Mojang - ") && !Files.isRegularFile(folder().resolve(settings.capeName))) {
            settings.capeName = "";
            if (settings.capeTheme.isEmpty()) settings.capeEnabled = false;
            FellesVisualsClient.saveSettings();
        }
        String name = CosmeticCatalog.wornImage(settings);
        if (name.isEmpty()) { release(); lastError = ""; return; }
        boolean animate = settings.capeAnimate;
        float amount = pixelation(name);
        final long expected;
        synchronized (FRAME_LOCK) {
            expected = ++generation;
            if (preparedFrame != null) { preparedFrame.close(); preparedFrame = null; }
            if (preparedLoad != null && preparedLoad.first() != null) preparedLoad.first().close();
            preparedLoad = null; framePending = false;
            loading = true; loadingName = name; loadingAnimate = animate; pixelationDirty = false;
        }
        FRAME_WORKER.execute(() -> {
            // A quick change of selection can supersede a queued decode before it starts.
            synchronized (FRAME_LOCK) { if (expected != generation) return; }
            PreparedLoad loaded;
            try {
                Path path = file(name);
                if (!Files.isRegularFile(path)) throw new IOException("Cape file not found: " + name);
                CapeImages.Picture picture = CapeImages.read(path);
                synchronized (FRAME_LOCK) { if (expected != generation) return; }
                CapeFormat found = picture.gif() ? null : CapeFormat.classify(picture.width(), picture.height());
                CapeFormat layout = found != null && found.valid() ? found : null;
                int count = layout != null ? layout.frames() : (picture.gif() && animate ? picture.frames().size() : 1);
                int[] times = layout != null ? new int[count] : (count > 1 ? picture.delays() : new int[] {100});
                if (layout != null) Arrays.fill(times, 100);
                NativeImage first = renderFrame(picture, layout, 0, amount, count > 1);
                loaded = new PreparedLoad(picture, layout, count, times, first, name, animate, amount, "");
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                LOGGER.log(Level.WARNING, "Could not load cape " + name, error);
                loaded = new PreparedLoad(null, null, 0, null, null, name, animate, amount,
                        "Could not load " + name + (error.getMessage() == null ? "" : ": " + error.getMessage()));
            }
            synchronized (FRAME_LOCK) {
                if (expected != generation) { if (loaded.first() != null) loaded.first().close(); return; }
                preparedLoad = loaded;
            }
        });
    }

    private static void installPreparedLoad() {
        PreparedLoad ready;
        synchronized (FRAME_LOCK) { ready = preparedLoad; preparedLoad = null; }
        if (ready == null) return;
        loading = false; lastError = ready.error();
        if (ready.first() == null) { release(); loadedName = ready.name(); loadedAnimate = ready.animate(); return; }
        if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        frameCount = ready.count(); delays = ready.delays();
        sourcePicture = frameCount > 1 ? ready.picture() : null;
        sourceLayout = ready.layout();
        texture = new DynamicTexture(() -> "FellesVisuals cape", ready.first());
        Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
        asset = new ClientAsset.ResourceTexture(TEXTURE, TEXTURE);
        loadedName = ready.name(); loadedAnimate = ready.animate(); loadedPixelation = ready.pixelation(); animated = frameCount > 1;
        label = ready.picture().video() ? "Video on cape - " + frameCount + " frames"
                : ready.picture().gif() ? "GIF on cape - " + frameCount + " frames" : "Picture on cape - " + ready.picture().width() + "x" + ready.picture().height();
        frame = 0; frameStartedMs = System.currentTimeMillis();
    }

    /** Build only the currently displayed atlas so high resolution animations do not retain one atlas per frame. */
    private static NativeImage renderFrame(CapeImages.Picture picture, CapeFormat layout, int index, float amount, boolean animation) {
        if (layout != null) {
            int cw = layout.canvasWidth(), ch = cw / 2;
            int[] argb = new int[cw * ch];
            int[] pixels = picture.frames().getFirst();
            int fw = layout.frameWidth(), fh = layout.frameHeight();
            int[] dims = CapeImages.pixelatedDimensions(fw, fh, amount);
            for (int y = 0; y < fh && y < ch; y++) for (int x = 0; x < fw && x < cw; x++) {
                int sx = (x * dims[0] / fw) * fw / dims[0];
                int sy = (y * dims[1] / fh) * fh / dims[1];
                argb[y * cw + x] = pixels[(index * fh + sy) * picture.width() + sx];
            }
            CapeImages.repairElytra(argb, cw);
            NativeImage canvas = new NativeImage(cw, ch, true);
            for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) canvas.setPixel(x, y, argb[y * cw + x]);
            return canvas;
        }
        int[] dims = CapeImages.pixelatedDimensions(picture.width(), picture.height(), amount);
        int[] reduced = CapeImages.pixelate(picture.frames().get(index), picture.width(), picture.height(), amount);
        int k = animation ? CapeImages.animatedScaleFor(dims[0], dims[1]) : CapeImages.scaleFor(dims[0], dims[1], 1);
        if (k > 128) throw new IllegalArgumentException("Source needs a cape texture larger than 8192 pixels; lower the pixelation slider");
        int[] cape = CapeImages.toCape(reduced, dims[0], dims[1], k, true);
        NativeImage canvas = new NativeImage(64 * k, 32 * k, false);
        for (int y = 0; y < 32 * k; y++) for (int x = 0; x < 64 * k; x++) canvas.setPixel(x, y, cape[y * 64 * k + x]);
        return canvas;
    }

    private static void requestFrame(int target) {
        synchronized (FRAME_LOCK) {
            if (framePending || sourcePicture == null) return;
            framePending = true;
            long expected = generation;
            CapeImages.Picture picture = sourcePicture;
            CapeFormat layout = sourceLayout;
            float amount = loadedPixelation;
            FRAME_WORKER.execute(() -> {
                synchronized (FRAME_LOCK) { if (expected != generation) return; }
                NativeImage result = null;
                try { result = renderFrame(picture, layout, target, amount, true); }
                catch (RuntimeException | OutOfMemoryError error) { LOGGER.log(Level.WARNING, "Could not prepare cape frame", error); }
                synchronized (FRAME_LOCK) {
                    if (expected != generation) { if (result != null) result.close(); return; }
                    if (preparedFrame != null) preparedFrame.close();
                    preparedFrame = result;
                    framePending = false;
                }
            });
        }
    }

    private static void uploadPreparedFrame() {
        NativeImage ready;
        synchronized (FRAME_LOCK) { ready = preparedFrame; preparedFrame = null; }
        if (ready != null) {
            if (texture != null) { texture.setPixels(ready); texture.upload(); }
            else ready.close();
        }
    }

    private static void release() {
        synchronized (FRAME_LOCK) {
            generation++; framePending = false; loading = false; loadingName = "";
            if (preparedLoad != null && preparedLoad.first() != null) preparedLoad.first().close();
            preparedLoad = null;
            if (preparedFrame != null) { preparedFrame.close(); preparedFrame = null; }
        }
        if (texture != null) Minecraft.getInstance().getTextureManager().release(TEXTURE);
        sourcePicture = null; sourceLayout = null; frameCount = 0;
        texture = null;
        asset = null;
        animated = false;
        pixelationDirty = false;
        loadedName = "";
        label = "";
    }

    public static void tick(Minecraft client) {
        var settings = FellesVisualsClient.settings();
        String current = CosmeticCatalog.wornImage(settings);
        String expected = loading ? loadingName : loadedName;
        boolean changed = !current.equals(expected);
        boolean animateToggled = !current.isEmpty() && selectedIsGif() && settings.capeAnimate != (loading ? loadingAnimate : loadedAnimate);
        if (changed || animateToggled || (pixelationDirty && System.currentTimeMillis() - pixelationChangedAt >= 300)) reload();
        else if (loading) installPreparedLoad();
    }

    /** Advances animated capes on the render frame with each frame's own delay, looping forever. */
    public static void frame() {
        if (loading || pixelationDirty || !animated || texture == null) return;
        var client = Minecraft.getInstance();
        var settings = FellesVisualsClient.settings();
        // The local player is not drawn in first person. Keep the current frame while hidden rather
        // than continuously converting and uploading huge textures nobody can see. Screens may
        // contain a player preview, so retain animation while a screen is open.
        if (!settings.capeEnabled || settings.hideCapes || !settings.capeTheme.isEmpty()
                || !loadedName.equals(settings.capeName) || CosmeticCatalog.concealedCapeFile(settings, loadedName)
                || (client.gui.screen() == null && client.player != null && client.getCameraEntity() == client.player
                    && client.options.getCameraType().isFirstPerson())) {
            frameStartedMs = System.currentTimeMillis();
            return;
        }
        uploadPreparedFrame();
        long now = System.currentTimeMillis();
        if (now - frameStartedMs > 2000) frameStartedMs = now; // after a pause, don't race to catch up
        int steps = 0;
        while (now - frameStartedMs >= delays[frame] && steps < frameCount) {
            frameStartedMs += delays[frame];
            frame = (frame + 1) % frameCount;
            steps++;
        }
        if (steps > 0) requestFrame(frame);
    }

    /** Your own player's skin with the custom cape (and matching elytra) swapped in. */
    public static PlayerSkin apply(PlayerSkin skin) { return apply(skin, FellesVisualsClient.settings()); }

    /** The skin with the cape of these settings swapped in; a preview loads its own custom image. */
    public static PlayerSkin apply(PlayerSkin skin, SkySettings s) { return apply(skin, s, false); }

    /** As {@link #apply(PlayerSkin, SkySettings)}, for another player's synced cape, loaded at full resolution. */
    public static PlayerSkin applyWorn(PlayerSkin skin, SkySettings s) { return apply(skin, s, true); }

    private static PlayerSkin apply(PlayerSkin skin, SkySettings s, boolean worn) {
        if (!active(s)) return skin;
        // Minecraft paints a missing elytra texture with the cape's, so "plain" must be said explicitly.
        ClientAsset.Texture plain = skin.elytra() != null ? skin.elytra() : PLAIN_ELYTRA_ASSET;
        // A themed cape's elytra wears the cape's shader (ThemedElytra), or the plain elytra with "Also on elytra" off.
        if (!s.capeTheme.isEmpty()) return new PlayerSkin(skin.body(), THEMED_ASSET, s.capeElytra ? THEMED_ASSET : plain, skin.model(), skin.secure());
        ClientAsset.ResourceTexture chosen = s == FellesVisualsClient.settings() ? asset
            : worn ? CapeTiles.wornAsset(s.capeName) : CapeTiles.asset(s.capeName);
        if (chosen == null) return skin;
        return new PlayerSkin(skin.body(), chosen, s.capeElytra ? chosen : plain, skin.model(), skin.secure());
    }
}
