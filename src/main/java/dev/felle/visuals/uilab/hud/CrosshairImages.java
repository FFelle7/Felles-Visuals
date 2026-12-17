package dev.felle.visuals.uilab.hud;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** PNG pictures for the Image crosshair and the image attack indicator, kept in config/fellesvisuals/crosshairs. */
public final class CrosshairImages {
    public record Loaded(Identifier id, int width, int height) {}

    private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("crosshairs");
    private static final Map<String, Loaded> LOADED = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static int next;

    private CrosshairImages() {}

    /** The texture for a saved picture, loading it the first time; null for none or an unreadable file. */
    public static Loaded get(String path) {
        if (path == null || path.isBlank()) return null;
        Loaded loaded = LOADED.get(path);
        if (loaded != null || FAILED.contains(path)) return loaded;
        try (InputStream input = Files.newInputStream(Path.of(path))) {
            NativeImage image = NativeImage.read(input);
            if (image.getWidth() > 1024 || image.getHeight() > 1024) {
                image.close();
                throw new IOException("Crosshair pictures can be at most 1024x1024");
            }
            // Pixel art stays sharp; larger pictures are smoothed as they are drawn smaller.
            boolean small = Math.max(image.getWidth(), image.getHeight()) <= 32;
            Identifier id = Identifier.fromNamespaceAndPath("fellesvisuals", "crosshair/image_" + next++);
            Minecraft.getInstance().getTextureManager().register(id, new Texture(image, small ? FilterMode.NEAREST : FilterMode.LINEAR));
            loaded = new Loaded(id, image.getWidth(), image.getHeight());
            LOADED.put(path, loaded);
            return loaded;
        } catch (IOException | RuntimeException error) {
            FAILED.add(path);
            return null;
        }
    }

    /** Opens the file picker; the chosen PNG is copied into the crosshairs folder and its path handed to {@code chosen}. */
    public static void choose(Consumer<String> chosen) {
        try { Files.createDirectories(FOLDER); } catch (IOException ignored) { }
        dev.felle.visuals.FileDialogs.open("PNG pictures", "png", FOLDER, false, paths -> {
            Path source = paths.getFirst();
            if (!source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) return;
            try {
                Path target = FOLDER.resolve(source.getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_"));
                if (!target.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize()))
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                String path = target.toAbsolutePath().toString();
                forget(path);
                chosen.accept(path);
                HudRuntime.save();
            } catch (IOException ignored) {
                // The picker stays usable; nothing changes.
            }
        }, () -> com.mojang.blaze3d.Blaze3D.openPath(FOLDER));
    }

    /** Drops a picture so the next use reads the file again (after it was replaced). */
    public static void forget(String path) {
        Loaded loaded = LOADED.remove(path);
        FAILED.remove(path);
        if (loaded != null) Minecraft.getInstance().getTextureManager().release(loaded.id());
    }

    public static String name(String path) {
        if (path == null || path.isBlank()) return "None";
        String name = Path.of(path).getFileName().toString();
        return FAILED.contains(path) ? name + " (unreadable)" : name;
    }

    private static final class Texture extends DynamicTexture {
        Texture(NativeImage image, FilterMode filter) {
            super(() -> "Crosshair picture", image);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(filter);
        }
    }
}
