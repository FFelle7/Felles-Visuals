package dev.felle.visuals.menu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.FileDialogs;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Full-resolution menu art with a single GPU texture and bounded streaming buffers for animation. */
public final class CustomMenuBackground {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("fellesvisuals", "menu/custom_background");
    private static final long IDLE_NS = 1_000_000_000L;
    private static MenuMedia.Frame image, uploaded;
    private static MenuMedia.Playback playback, pending;
    private static DynamicTexture texture;
    private static int request;
    private static boolean attempted, opening;
    private static long lastDraw;
    private static String status = "Preset scene";

    private CustomMenuBackground() {}

    public static boolean selected() { return !MenuSettings.get().mainMenuBackgroundFile.isBlank(); }

    public static String status() {
        int progress = FfmpegInstaller.progress();
        if (opening && progress >= 0) return "Downloading FFmpeg… " + progress + "%";
        String quality = quality();
        return quality.isEmpty() ? status : status + " · " + quality;
    }

    public static void choose() {
        FileDialogs.open("Images and videos", "png;jpg;jpeg;bmp;gif;mp4;webm;mov;mkv",
                Minecraft.getInstance().gameDirectory.toPath(), false, files -> load(files.getFirst()),
                () -> status = "File picker unavailable");
    }

    public static void reset() {
        close();
        MenuSettings.get().mainMenuBackgroundFile = "";
        MenuSettings.save();
        status = "Preset scene";
    }

    public static void resetPlayback() { close(); }

    static void close() {
        request++;
        attempted = false;
        opening = false;
        if (pending != null) pending.close();
        pending = null;
        clear();
    }

    static void tick() {
        if (playback != null && System.nanoTime() - lastDraw > IDLE_NS) {
            clear();
            if (!opening) attempted = false;
        }
    }

    private static void load(Path file) {
        Minecraft client = Minecraft.getInstance();
        int generation = ++request;
        attempted = true;
        opening = true;
        if (pending != null) pending.close();
        pending = null;
        status = "Opening…";
        int limit = RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize();
        if (MenuMedia.animated(file)) {
            var window = client.getWindow();
            MenuMedia.Playback next = new MenuMedia.Playback(file, limit, MenuSettings.get().includeVideoAudio,
                    window.getWidth(), window.getHeight());
            pending = next;
            next.ready.whenComplete((unused, error) -> client.execute(() -> {
                if (generation != request) return;
                pending = null;
                opening = false;
                if (error == null) apply(file, null, next);
                else showError(error);
            }));
        } else {
            CompletableFuture.supplyAsync(() -> {
                try {
                    return MenuMedia.readImage(file, limit);
                } catch (IOException error) {
                    throw new CompletionException(error);
                }
            }).whenComplete((decoded, error) -> client.execute(() -> {
                if (generation != request) return;
                opening = false;
                if (error == null) apply(file, decoded, null);
                else showError(error);
            }));
        }
    }

    private static void showError(Throwable error) {
        if (error instanceof CompletionException wrapped) error = wrapped.getCause();
        status = error instanceof IOException ? error.getMessage() : "Could not read background";
    }

    private static void apply(Path file, MenuMedia.Frame decoded, MenuMedia.Playback next) {
        clear();
        image = decoded;
        playback = next;
        lastDraw = System.nanoTime();
        String selected = file.toAbsolutePath().toString();
        if (!selected.equals(MenuSettings.get().mainMenuBackgroundFile)) {
            MenuSettings.get().mainMenuBackgroundFile = selected;
            MenuSettings.save();
        }
        status = file.getFileName().toString();
    }

    /** The size and frame rate the background video decodes at, or "" for a picture or nothing. */
    public static String quality() { return playback == null ? "" : playback.quality(); }

    private static void clear() {
        if (playback != null) playback.close();
        playback = null;
        if (texture != null) Minecraft.getInstance().getTextureManager().release(ID);
        texture = null;
        image = null;
        uploaded = null;
    }

    private static final class BackgroundTexture extends DynamicTexture {
        BackgroundTexture(NativeImage image) {
            super(() -> "Custom menu background", image);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }

    private static void upload(MenuMedia.Frame frame) {
        MenuMedia.Size size = frame.size();
        if (texture != null && !uploaded.size().equals(size)) {
            Minecraft.getInstance().getTextureManager().release(ID);
            texture = null;
        }
        NativeImage pixels = texture == null ? new NativeImage(size.width(), size.height(), false) : texture.getPixels();
        pixels.getPixelBytes().put(frame.rgba());
        if (texture == null) {
            texture = new BackgroundTexture(pixels);
            Minecraft.getInstance().getTextureManager().register(ID, texture);
        } else {
            texture.upload();
        }
        uploaded = frame;
    }

    public static boolean drawLoading(GuiGraphicsExtractor graphics) {
        if (!MenuSettings.get().loadingBackground || !selected()) return false;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        if (!draw(graphics, width, height)) return false;
        graphics.fill(0, 0, width, height, 0x8C000000);
        return true;
    }

    static boolean draw(GuiGraphicsExtractor graphics, int width, int height) {
        lastDraw = System.nanoTime();
        if (!attempted && selected()) {
            try {
                load(Path.of(MenuSettings.get().mainMenuBackgroundFile));
            } catch (IllegalArgumentException error) {
                attempted = true;
                status = "Invalid background path";
            }
        }
        if (image != null && uploaded == null) upload(image);
        if (playback != null) playback.show(CustomMenuBackground::upload, uploaded);
        if (texture == null) return false;

        int w = uploaded.size().width(), h = uploaded.size().height();
        graphics.fill(0, 0, width, height, 0xFF000000);
        if (MenuSettings.get().zoomToFill && w > 0 && h > 0 && width > 0 && height > 0) {
            int uWidth = w, vHeight = h;
            float u = 0, v = 0;
            if ((long) w * height > (long) width * h) {
                uWidth = Math.max(1, Math.round((float) h * width / height));
                u = (w - uWidth) * 0.5f;
            } else if ((long) w * height < (long) width * h) {
                vHeight = Math.max(1, Math.round((float) w * height / width));
                v = (h - vHeight) * 0.5f;
            }
            graphics.blit(RenderPipelines.GUI_TEXTURED, ID, 0, 0, u, v, width, height, uWidth, vHeight, w, h, -1);
        } else {
            graphics.blit(RenderPipelines.GUI_TEXTURED, ID, 0, 0, 0, 0, width, height, w, h, w, h, -1);
        }
        return true;
    }
}
