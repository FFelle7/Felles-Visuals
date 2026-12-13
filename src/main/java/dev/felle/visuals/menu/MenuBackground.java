package dev.felle.visuals.menu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.sky.MenuSky;
import dev.felle.visuals.ui.Glass;
import java.awt.image.BufferedImage;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The menu backdrop: the chosen sky shader rendered live, particles on top and a soft vignette. Also drawn behind
 * the hub and in place of the panorama when no world is loaded.
 */
public final class MenuBackground {
    private static final Logger LOGGER = LogManager.getLogger("FellesVisuals");
    private static final Identifier TITLE = Identifier.fromNamespaceAndPath("fellesvisuals", "menu/title");
    private static final MenuParticles PARTICLES = new MenuParticles();
    private static CompletableFuture<BufferedImage> titleJob;
    private static boolean titleReady;
    private static MenuTheme shown;
    private static float fade, lookX, lookY;
    private static long lastFrame;

    private static boolean drawingPanorama;

    private MenuBackground() {}

    /** True while the Default scene is drawing Minecraft's own panorama through this class. */
    public static boolean drawingPanorama() { return drawingPanorama; }

    /** Linear-filtered, so the wordmark scales smoothly. */
    private static final class SmoothTexture extends DynamicTexture {
        SmoothTexture(NativeImage image) {
            super(() -> "FellesVisuals menu title", image);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }

    /** Starts drawing the wordmark early so the menu opens with it. */
    public static void prepare() { titleJob(); }

    public static void draw(GuiGraphicsExtractor g, int width, int height, double mouseX, double mouseY, float alpha) {
        if (!(Minecraft.getInstance().gui.screen() instanceof net.minecraft.client.gui.screens.LevelLoadingScreen)
                && CustomMenuBackground.draw(g, width, height)) return;
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        MenuSettings settings = MenuSettings.get();
        MenuTheme theme = settings.theme;
        // A short dip through black when the scene changes, so the sky never pops.
        if (theme != shown) fade = Glass.approach(fade, 0, dt, 9f);
        if (fade < 0.03f || shown == null) shown = theme;
        if (theme == shown) fade = Glass.approach(fade, 1, dt, 2.5f);
        float targetX = settings.parallax ? (float) (mouseX / Math.max(1, width) - 0.5) : 0;
        float targetY = settings.parallax ? (float) (mouseY / Math.max(1, height) - 0.5) : 0;
        lookX = Glass.approach(lookX, targetX, dt, 2f);
        lookY = Glass.approach(lookY, targetY, dt, 2f);

        if (shown.panorama()) {
            // Minecraft's own panorama. While it draws, PanoramaSceneMixin lets the call through instead of sending it
            // back here (the scene may already have changed while this one fades out).
            drawingPanorama = true;
            try { Minecraft.getInstance().gameRenderer.panorama().extractRenderState(g, width, height); }
            finally { drawingPanorama = false; }
            if (fade < 1) g.fill(0, 0, width, height, Glass.fade(0xFF000000, 1 - fade));
            return;
        }
        g.fill(0, 0, width, height, 0xFF05060E);
        MenuSky.View view = new MenuSky.View(shown.sky, settings.sunAngle(), settings.tilt, settings.motion, settings.brightness, settings.clouds);
        if (!MenuSky.draw(g, view, width, height, lookX, lookY, alpha * fade)) {
            int accent = shown.accent;
            g.fillGradient(0, 0, width, height, Glass.fade(0xFF070A1C, alpha), Glass.fade(0xFF000000 | Glass.lerp(0x10142E, accent, 0.25f), alpha));
        }
        PARTICLES.draw(g, settings.activeEffect(), shown.accent, width, height, dt, -lookX * width * 0.04f, -lookY * height * 0.03f, alpha * fade, settings.effectAmount);
    }

    private static CompletableFuture<BufferedImage> titleJob() {
        if (titleJob == null) titleJob = CompletableFuture.supplyAsync(() -> MenuWordmark.paint("Felle's Visuals", 160, 0xC9C2FF));
        return titleJob;
    }

    /** Draws the wordmark centred on {@code cx}, {@code height} GUI units tall; returns false while it is not ready. */
    public static boolean drawTitle(GuiGraphicsExtractor g, float cx, float y, float height, int color) {
        CompletableFuture<BufferedImage> job = titleJob();
        if (!job.isDone() || job.isCompletedExceptionally()) return false;
        BufferedImage image = job.join();
        int tw = image.getWidth(), th = image.getHeight();
        if (!titleReady) {
            NativeImage pixels = new NativeImage(tw, th, false);
            for (int py = 0; py < th; py++) for (int px = 0; px < tw; px++) pixels.setPixel(px, py, image.getRGB(px, py));
            Minecraft.getInstance().getTextureManager().register(TITLE, new SmoothTexture(pixels));
            titleReady = true;
            LOGGER.debug("Menu wordmark ready ({}x{})", tw, th);
        }
        float scale = height / th;
        g.pose().pushMatrix();
        g.pose().translate(cx - tw * scale / 2, y);
        g.pose().scale(scale, scale);
        g.blit(RenderPipelines.GUI_TEXTURED, TITLE, 0, 0, 0, 0, tw, th, tw, th, tw, th, color);
        g.pose().popMatrix();
        return true;
    }
}
