package dev.felle.visuals.cosmetics.hat;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * The hats you can wear: three built in and any models imported into config/fellesvisuals/hats, each in a
 * folder of its own. Imported models load in the background and their textures upload on the client thread.
 */
public final class Hats {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("hats.json");
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("hats");
    private static final int KEEP_LOADED = 4;
    private static HatSettings settings;
    private static List<String> customs;
    private static long scannedAt;
    private static String message = "";

    /** A custom model in memory: loading, loaded (mesh and texture) or failed (error). */
    private static final class Loaded {
        HatMesh mesh;
        Identifier texture;
        String error;
        long usedAt;
    }
    private static final Map<String, Loaded> LOADED = new HashMap<>();
    private static int textureSerial;


    private Hats() {}

    public static HatSettings settings() {
        if (settings == null) settings = HatSettings.load(FILE);
        return settings;
    }

    public static void save() { settings().save(FILE); }

    private static boolean folderMade;

    /** The hats folder. It is created once a session: hat tiles ask for it every frame. */
    public static Path folder() {
        if (folderMade) return DIR;
        try {
            Files.createDirectories(DIR);
            folderMade = true;
        } catch (IOException ignored) {
            // Opening or listing the folder reports the problem.
        }
        return DIR;
    }

    public static void openFolder() { com.mojang.blaze3d.Blaze3D.openPath(folder()); }

    /** The last import or removal result, for the lab's status line; cleared once read. */
    public static String takeMessage() {
        String m = message;
        message = "";
        return m;
    }

    // ------------------------------------------------------------------ the list

    /** Built-in hats first, then imported ones by name. Rescanned every few seconds so dropped-in files appear. */
    public static List<String> all() {
        long now = System.nanoTime();
        if (customs == null || now - scannedAt > 3_000_000_000L) {
            customs = scan();
            scannedAt = now;
        }
        List<String> out = new ArrayList<>(List.of(HatSettings.STRAW, HatSettings.SILVER_HORNS, HatSettings.GOLD_HORNS));
        var player = dev.felle.visuals.FellesVisualsClient.settings();
        out.removeIf(id -> dev.felle.visuals.cosmetics.CosmeticCatalog.concealedHat(player, id));
        out.addAll(customs);
        return out;
    }

    public static String name(String id) {
        return switch (id) {
            case HatSettings.CROWN -> "Crown";
            case HatSettings.HALO -> "Halo";
            case HatSettings.SERAPH_HALO -> "Seraph Halo";
            case HatSettings.STRAW -> "Straw Hat";
            case HatSettings.SILVER_HORNS -> "Silver Horns";
            case HatSettings.GOLD_HORNS -> "Gold Horns";
            default -> {
                String path = id.substring(HatSettings.CUSTOM_PREFIX.length());
                String file = path.substring(path.lastIndexOf('/') + 1);
                yield HatImport.baseName(file);
            }
        };
    }

    private static List<String> scan() {
        List<String> out = new ArrayList<>();
        Path dir = folder();
        try (Stream<Path> entries = Files.list(dir)) {
            for (Path entry : entries.sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
                Path model = Files.isDirectory(entry) ? modelIn(entry) : HatFormats.supported(entry.getFileName().toString()) ? entry : null;
                if (model != null) out.add(HatSettings.CUSTOM_PREFIX + dir.relativize(model).toString().replace('\\', '/'));
            }
        } catch (IOException ignored) {
            // No folder yet: no imported hats.
        }
        return out;
    }

    /** The model in a hat folder: the one named like the folder, else the first one. */
    private static Path modelIn(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            List<Path> models = files.filter(p -> HatFormats.supported(p.getFileName().toString())).sorted().toList();
            String name = folder.getFileName().toString();
            return models.stream().filter(p -> HatImport.baseName(p.getFileName().toString()).equals(name)).findFirst()
                .orElse(models.isEmpty() ? null : models.getFirst());
        }
    }

    /** The model file behind a custom id, or null when it is not one or would point outside the hats folder. */
    static Path file(String id) {
        if (id == null || !id.startsWith(HatSettings.CUSTOM_PREFIX)) return null;
        Path dir = folder().toAbsolutePath().normalize();
        Path file = dir.resolve(id.substring(HatSettings.CUSTOM_PREFIX.length())).normalize();
        return file.startsWith(dir) && !file.equals(dir) ? file : null;
    }

    // ------------------------------------------------------------------ loading

    /** The custom model's mesh once loaded; starts loading it on first ask. Null while loading or when it failed. */
    public static HatMesh mesh(String id) {
        Loaded loaded = loaded(id);
        return loaded == null ? null : loaded.mesh;
    }

    public static Identifier texture(String id) {
        Loaded loaded = loaded(id);
        return loaded == null ? null : loaded.texture;
    }

    /** "Loading…", the error, or a summary such as "1 204 triangles · 64×64 texture · Blockbench". */
    public static String status(String id) {
        if (HatSettings.builtIn(id)) return HatSettings.recolourable(id) ? "Built-in · recolourable" : "Built-in";
        Loaded loaded = loaded(id);
        if (loaded == null) return "Missing file";
        if (loaded.error != null) return loaded.error;
        if (loaded.mesh == null) return "Loading…";
        HatMesh mesh = loaded.mesh;
        return String.format(Locale.ROOT, "%,d triangles · %d×%d texture · %s", mesh.triangleCount(), mesh.atlasWidth(), mesh.atlasHeight(),
            HatFormats.label(id));
    }

    private static Loaded loaded(String id) {
        Path file = file(id);
        if (file == null) return null;
        Loaded loaded = LOADED.get(id);
        if (loaded == null) {
            Loaded fresh = new Loaded();
            LOADED.put(id, fresh);
            loaded = fresh;
            CompletableFuture.supplyAsync(() -> {
                try {
                    return HatFormats.read(file);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }, Util.backgroundExecutor()).whenComplete((mesh, error) -> Minecraft.getInstance().execute(() -> {
                if (LOADED.get(id) != fresh) return; // removed or reloaded meanwhile
                if (error != null) fresh.error = reason(error);
                else upload(fresh, mesh);
            }));
            evictOld();
        }
        loaded.usedAt = System.nanoTime();
        return loaded;
    }

    private static void upload(Loaded loaded, HatMesh mesh) {
        NativeImage image = new NativeImage(mesh.atlasWidth(), mesh.atlasHeight(), false);
        for (int y = 0; y < mesh.atlasHeight(); y++) for (int x = 0; x < mesh.atlasWidth(); x++) image.setPixel(x, y, mesh.atlasPixel(x, y));
        Identifier id = Identifier.fromNamespaceAndPath("fellesvisuals", "hat/custom_" + textureSerial++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "FellesVisuals hat", image));
        loaded.texture = id;
        loaded.mesh = mesh;
    }

    private static String reason(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof java.io.UncheckedIOException) && cause.getCause() != null) cause = cause.getCause();
        String text = cause.getMessage();
        return "Couldn't load: " + (text == null || text.isBlank() ? cause.getClass().getSimpleName() : text);
    }

    /** Keeps the few most recently used models in memory; the selected hat is never dropped. */
    private static void evictOld() {
        if (LOADED.size() <= KEEP_LOADED) return;
        String keep = settings().selected;
        LOADED.entrySet().stream().filter(e -> !e.getKey().equals(keep))
            .min(Comparator.comparingLong(e -> e.getValue().usedAt))
            .ifPresent(e -> unload(e.getKey()));
    }

    private static void unload(String id) {
        Loaded loaded = LOADED.remove(id);
        if (loaded != null && loaded.texture != null) Minecraft.getInstance().getTextureManager().release(loaded.texture);
    }

    // ------------------------------------------------------------------ import and removal

    /** Opens the system file picker; models and pictures may be picked together (an OBJ and its PNG). */
    public static void pickFiles() {
        dev.felle.visuals.FileDialogs.open("3D models and textures", "bbmodel;obj;gltf;glb;png;jpg;jpeg", folder(), true,
                Hats::importFiles, () -> { openFolder(); message = "Put models in this folder, then drag them into the hat library"; });
    }

    /** Copies the picked files in and wears the first imported hat. */
    public static void importFiles(List<Path> picked) {
        try {
            List<Path> models = HatImport.importModels(folder(), picked);
            customs = null;
            Path dir = folder().toAbsolutePath().normalize();
            String id = HatSettings.CUSTOM_PREFIX + dir.relativize(models.getFirst().toAbsolutePath().normalize()).toString().replace('\\', '/');
            HatSettings s = settings();
            s.selected = id;
            s.enabled = true;
            save();
            message = models.size() == 1 ? "Imported " + name(id) : "Imported " + models.size() + " hats";
        } catch (IOException | RuntimeException e) {
            message = "Import failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** Deletes an imported hat's folder (the copy made on import; the original file is untouched). */
    public static void remove(String id) {
        Path file = file(id);
        if (file == null) return;
        unload(id);
        Path dir = folder().toAbsolutePath().normalize();
        Path target = file.getParent().equals(dir) ? file : file.getParent();
        try (Stream<Path> walk = Files.walk(target)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            settings().forget(id);
            save();
            customs = null;
            message = "Removed " + name(id);
        } catch (IOException e) {
            message = "Couldn't remove: " + e.getMessage();
        }
    }

    /** Forgets a loaded model so the next draw reads the file again (after editing it in Blockbench, say). */
    public static void reload(String id) {
        unload(id);
        message = "Reloading " + name(id);
    }
}
