package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;

/**
 * Independently animated cape textures: small ones for the cape library tiles, and full-resolution ones for capes
 * other players wear ({@link #wornAsset}).
 */
public final class CapeTiles {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final int MAX_CACHED_TILES = Runtime.getRuntime().maxMemory() <= 3L * 1024L * 1024L * 1024L ? 16 : 32;
    private static final java.util.LinkedHashMap<String, Tile> TILES = new java.util.LinkedHashMap<>(16, 0.75f, true);
    private static final Set<String> FAILED = new HashSet<>();
    private static final java.util.concurrent.ExecutorService DECODER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "FellesVisuals cape previews"); thread.setDaemon(true); return thread;
    });
    private static final Map<String, java.util.concurrent.CompletableFuture<Prepared>> PENDING = new HashMap<>();
    private record Prepared(List<NativeImage> frames, int[] delays, float amount) {}
    /** Prefix of the cache keys of worn capes, which are kept apart from the library tiles of the same file. */
    private static final String WORN = "\u0001worn/";
    /** Every frame of a worn cape stays in memory: frames times texture size is held under this. */
    private static final long WORN_BUDGET_BYTES = 96L * 1024 * 1024;
    private static final int WORN_STILL_SCALE = 64, WORN_ANIMATED_SCALE = 32;
    private CapeTiles() {}

    private static final class Tile {
        final Identifier id;
        final ClientAsset.ResourceTexture asset;
        final DynamicTexture texture;
        final List<NativeImage> frames;
        final int[] delays;
        final float amount;
        int frame;
        long started = System.currentTimeMillis(), dirtySince;
        Tile(Identifier id, DynamicTexture texture, List<NativeImage> frames, int[] delays, float amount) {
            this.id = id; this.texture = texture; this.frames = frames; this.delays = delays; this.amount = amount;
            this.asset = new ClientAsset.ResourceTexture(id, id);
        }
        void advance() {
            if (frames.size() < 2) return;
            long now = System.currentTimeMillis();
            if (now - started > 2000) started = now;
            int steps = 0;
            while (now - started >= delays[frame] && steps < frames.size()) {
                started += delays[frame]; frame = (frame + 1) % frames.size(); steps++;
            }
            if (steps > 0 && texture.getPixels() != null) {
                texture.getPixels().copyFrom(frames.get(frame)); texture.upload();
            }
        }
        void close() {
            Minecraft.getInstance().getTextureManager().release(id);
            for (NativeImage frame : frames) frame.close();
        }
    }

    /** Each visible tile advances using that GIF's own delays, independently of the worn cape. */
    public static ClientAsset.ResourceTexture asset(String name) { return asset(name, name); }

    /** A cape another player wears, at up to the resolution your own cape loads at (bounded for long GIFs). */
    public static ClientAsset.ResourceTexture wornAsset(String name) { return asset(WORN + name, name); }

    private static ClientAsset.ResourceTexture asset(String name, String file) {
        Tile tile = TILES.get(name);
        var pending = PENDING.get(name);
        if (pending != null && pending.isDone()) {
            PENDING.remove(name);
            Prepared ready = null;
            try { ready = pending.getNow(null); }
            catch (java.util.concurrent.CompletionException error) {
                LOGGER.log(Level.WARNING, "Could not prepare cape tile " + name, error.getCause());
            }
            if (ready == null) FAILED.add(name);
            else {
                if (tile != null) for (NativeImage frame : tile.frames) frame.close();
                NativeImage first = new NativeImage(ready.frames().getFirst().getWidth(), ready.frames().getFirst().getHeight(), false);
                first.copyFrom(ready.frames().getFirst());
                Identifier id = Identifier.fromNamespaceAndPath("fellesvisuals", (name.startsWith(WORN) ? "cape/worn/" : "cape/tile/") + safePath(file));
                DynamicTexture texture = new DynamicTexture(() -> "Cape tile", first);
                Minecraft.getInstance().getTextureManager().register(id, texture);
                tile = new Tile(id, texture, ready.frames(), ready.delays(), ready.amount());
                TILES.put(name, tile);
                evictExcessTiles();
            }
        }
        if (tile == null && !PENDING.containsKey(name) && !FAILED.contains(name)) request(name, file);
        if (tile == null) return null;
        float requested = CapeManager.pixelation(file);
        if (Math.abs(tile.amount - requested) > 0.0001f) {
            if (tile.dirtySince == 0) tile.dirtySince = System.currentTimeMillis();
            if (System.currentTimeMillis() - tile.dirtySince > 350 && !PENDING.containsKey(name)) request(name, file);
        } else tile.dirtySince = 0;
        tile.advance();
        return tile.asset;
    }

    private static void evictExcessTiles() {
        while (TILES.size() > MAX_CACHED_TILES) {
            var it = TILES.entrySet().iterator();
            if (!it.hasNext()) break;
            var eldest = it.next();
            it.remove();
            eldest.getValue().close();
        }
    }

    public static void resetWorn() {
        var it = TILES.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (entry.getKey().startsWith(WORN)) {
                it.remove();
                entry.getValue().close();
            }
        }
        FAILED.removeIf(k -> k.startsWith(WORN));
    }

    static void prepareBundled() {
        for (String name : CosmeticCatalog.bundledCapes()) asset(name);
        for (String name : CosmeticCatalog.mojangCapes()) asset(name);
    }

    private static void request(String name, String file) {
        float amount = CapeManager.pixelation(file);
        boolean worn = name.startsWith(WORN);
        // Finding the file can mean unpacking a bundled cape from the jar (megabytes for an animated one): that
        // happens on the decoder thread with the decoding, never on the frame that opens the library.
        var future = java.util.concurrent.CompletableFuture.supplyAsync(() -> load(CapeManager.file(file), file, amount, worn), DECODER);
        PENDING.put(name, future);
        future.whenCompleteAsync((prepared, failure) -> {
            if (PENDING.get(name) == future) asset(name, file);
        }, Minecraft.getInstance());
    }

    private static Prepared load(java.nio.file.Path file, String name, float amount, boolean worn) {
        List<NativeImage> frames = new ArrayList<>();
        try {
            CapeImages.Picture picture = CapeImages.read(file);
            CapeFormat layout = picture.gif() ? null : CapeFormat.classify(picture.width(), picture.height());
            int[] delays;
            if (layout != null && layout.valid()) {
                for (int f = 0; f < layout.frames(); f++) {
                    int cw = layout.canvasWidth(), ch = cw / 2;
                    int[] argb = new int[cw * ch];
                    int[] pixels = picture.frames().getFirst();
                    int fw = layout.frameWidth(), fh = layout.frameHeight();
                    int[] dims = CapeImages.pixelatedDimensions(fw, fh, amount);
                    for (int y = 0; y < layout.frameHeight() && y < ch; y++)
                        for (int x = 0; x < layout.frameWidth() && x < cw; x++)
                            argb[y * cw + x] = pixels[(f * fh + (y * dims[1] / fh) * fh / dims[1]) * picture.width() + (x * dims[0] / fw) * fw / dims[0]];
                    CapeImages.repairElytra(argb, cw);
                    NativeImage canvas = new NativeImage(cw, ch, true);
                    for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) canvas.setPixel(x, y, argb[y * cw + x]);
                    frames.add(canvas);
                }
                delays = new int[frames.size()]; java.util.Arrays.fill(delays, 100);
            } else {
                int[] dims = CapeImages.pixelatedDimensions(picture.width(), picture.height(), amount);
                int k = worn ? wornScale(dims[0], dims[1], picture.frames().size()) : Math.min(4, CapeImages.scaleFor(dims[0], dims[1], 1));
                for (int[] original : picture.frames()) {
                    int[] reduced = CapeImages.pixelate(original, picture.width(), picture.height(), amount);
                    int[] pixels = CapeImages.toCape(reduced, dims[0], dims[1], k, amount < 0.999f);
                    NativeImage canvas = new NativeImage(64 * k, 32 * k, false);
                    for (int y = 0; y < 32 * k; y++) for (int x = 0; x < 64 * k; x++) canvas.setPixel(x, y, pixels[y * 64 * k + x]);
                    frames.add(canvas);
                }
                delays = picture.delays();
            }
            return new Prepared(frames, delays, amount);
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            for (NativeImage frame : frames) frame.close();
            LOGGER.log(Level.WARNING, "Could not load cape tile " + name, error);
            return null;
        }
    }

    /** As sharp as the picture needs, up to your own cape's limits, with every frame together within the budget. */
    private static int wornScale(int width, int height, int frames) {
        int k = Math.min(frames > 1 ? WORN_ANIMATED_SCALE : WORN_STILL_SCALE, CapeImages.scaleFor(width, height, 1));
        long perScaleSquared = 64L * 32L * 4L * Math.max(1, frames);
        int budget = (int) Math.floor(Math.sqrt((double) WORN_BUDGET_BYTES / perScaleSquared));
        return Math.max(1, Math.min(k, budget));
    }

    private static String safePath(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_") + "_" + Integer.toUnsignedString(name.hashCode(), 16);
    }
}
