package dev.felle.visuals.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.SkyTint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/**
 * Still pictures of a sky style for the hub's preview strip, drawn by the real sky shader into small textures.
 * Each picture is drawn once and kept until its style, time of day, hue, brightness or size changes, and at most one
 * is drawn per frame. They use their own uniform storage (PremiumSkyRenderer.renderThumbnail), so this is safe with a
 * world loaded.
 */
public final class SkyThumbnails {
    /** Slots on screen at once: three times of day, or one wide picture. */
    private static final int SLOTS = 3;
    private static final Slot[] slots = new Slot[SLOTS];
    private static final long RENDER_GAP_NANOS = 40_000_000L;
    private static long lastRenderNanos;
    private static boolean broken;

    private SkyThumbnails() {}

    /** What one picture shows: a time of day for skies that follow the world, or the fixed scene. */
    public enum Moment {
        DAY("Day", dev.felle.visuals.menu.MenuTheme.MenuTime.DAY.sunAngle),
        GOLDEN_HOUR("Golden hour", dev.felle.visuals.menu.MenuTheme.MenuTime.SUNSET.sunAngle),
        NIGHT("Night", dev.felle.visuals.menu.MenuTheme.MenuTime.NIGHT.sunAngle),
        FIXED("", dev.felle.visuals.menu.MenuTheme.MenuTime.DAY.sunAngle);

        public final String label;
        final float sunAngle;

        Moment(String label, float sunAngle) {
            this.label = label;
            this.sunAngle = sunAngle;
        }
    }

    private static final class Target extends AbstractTexture {
        final int width, height;

        Target(int width, int height) {
            this.width = width;
            this.height = height;
            var device = RenderSystem.getDevice();
            texture = device.createTexture("FellesVisuals sky preview", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, false);
        }

        @Override public void close() {
            if (textureView != null) { textureView.close(); textureView = null; }
            if (texture != null) { texture.close(); texture = null; }
        }
    }

    private static final class Slot {
        final Identifier id;
        Target target;
        String key;

        Slot(int index) { id = Identifier.fromNamespaceAndPath("fellesvisuals", "dynamic/sky_preview_" + index); }
    }

    /**
     * Draws the picture for {@code style} at {@code moment} into the GUI rectangle. Returns false while the picture
     * is not ready yet (it is drawn on a later frame) or cannot be drawn; the caller then shows a placeholder.
     */
    public static boolean draw(GuiGraphicsExtractor g, int slot, SkyStyle style, Moment moment, int x, int y, int w, int h, float alpha) {
        if (broken || w <= 0 || h <= 0 || slot < 0 || slot >= SLOTS) return false;
        Minecraft mc = Minecraft.getInstance();
        double scale = mc.getWindow().getGuiScale();
        int width = Math.clamp(Math.round(w * scale), 16, 768), height = Math.clamp(Math.round(h * scale), 16, 432);
        SkySettings settings = FellesVisualsClient.settings();
        float[] tint = tint(settings, style);
        String key = style.name() + '|' + moment + '|' + width + 'x' + height + '|' + tint[0] + '|' + tint[1] + '|' + settings.brightness
            + '|' + settings.auroraColor + '|' + settings.cloudsEnabled + '|' + settings.cloudCoverage + '|' + settings.showMoon
            + '|' + settings.quality + '|' + java.util.Arrays.hashCode(settings.paletteUniforms(style)) + '|' + PremiumSkyRenderer.generation();
        Slot s = slots[slot] == null ? slots[slot] = new Slot(slot) : slots[slot];
        if (!key.equals(s.key)) {
            // One picture per frame at most: each render ends a frame of its uniform storage, and two renders in the
            // same frame could reuse a buffer slot the GPU has not read yet. A short gap guarantees a new frame.
            long now = System.nanoTime();
            if (now - lastRenderNanos < RENDER_GAP_NANOS) return false;
            lastRenderNanos = now;
            if (!render(mc, s, style, moment, width, height, tint, settings)) return false;
            s.key = key;
        }
        return blit(g, s, x, y, w, h, alpha);
    }

    private static boolean render(Minecraft mc, Slot s, SkyStyle style, Moment moment, int width, int height, float[] tint, SkySettings settings) {
        if (s.target == null || s.target.width != width || s.target.height != height) {
            if (s.target != null) mc.getTextureManager().release(s.id);
            s.target = null;
            try {
                Target created = new Target(width, height);
                mc.getTextureManager().register(s.id, created);
                s.target = created;
            } catch (RuntimeException error) {
                broken = true;
                return false;
            }
        }
        float sunAngle = style.nightOnly() ? (float) Math.PI : moment.sunAngle;
        float day = Math.clamp((float) Math.cos(sunAngle) * 2.2f + 0.4f, 0f, 1f);
        float[] fog = style.fixedLook() || style.painted() ? PremiumSkyRenderer.styleFog(settings, style, (float) Math.cos(sunAngle)) : null;
        if (fog != null && style == SkyStyle.LIGHTNING) fog = PremiumSkyRenderer.styleTint(fog, tint[0], tint[1]);
        if (!PremiumSkyRenderer.renderThumbnail(s.target.getTextureView(), width, height, style, view(style, moment, width, height),
                sunAngle, day, tint, fog)) {
            broken = true;
            return false;
        }
        return true;
    }

    private static boolean blit(GuiGraphicsExtractor g, Slot s, int x, int y, int w, int h, float alpha) {
        if (s.target == null) return false;
        int color = (Math.round(Math.clamp(alpha, 0f, 1f) * 255) << 24) | 0xFFFFFF;
        g.blit(RenderPipelines.GUI_TEXTURED, s.id, x, y, 0, 0, w, h, s.target.width, s.target.height, s.target.width, s.target.height, color);
        return true;
    }

    /**
     * The camera for a picture: turned toward what makes the sky (its sun, moon, aurora or black hole), looking a
     * little above the horizon. Headings use the same yaw as SkyPreview: 0 south, 90 west, 180 north, 270 east.
     */
    private static Matrix4f view(SkyStyle style, Moment moment, int width, int height) {
        float yaw = switch (style) {
            case NEBULA, ECLIPSE, SOLSTICE, SINGULARITY, POLAR_NIGHT, INFERNO, RINGED_PLANET, COSMIC_VORTEX -> 180f;
            case WINTER -> moment == Moment.NIGHT ? 180f : 0f;
            case AFTERGLOW, TWILIGHT -> 90f;
            case DAYBREAK -> 270f;
            default -> moment == Moment.GOLDEN_HOUR ? 90f : 25f;
        };
        float pitch = dev.felle.visuals.SkyArt.supports(style) ? 8f : 16f;
        double a = Math.toRadians(yaw), p = Math.toRadians(pitch);
        float dx = (float) (-Math.sin(a) * Math.cos(p)), dy = (float) Math.sin(p), dz = (float) (Math.cos(a) * Math.cos(p));
        // The GUI samples render targets upside down, so the sky is rendered mirrored to come out upright.
        return new Matrix4f().scaling(1f, -1f, 1f)
            .mul(new Matrix4f().perspective((float) Math.toRadians(70), width / (float) height, 0.05f, 1000f))
            .lookAt(0f, 0f, 0f, dx, dy, dz, 0f, 1f, 0f).invert();
    }

    /** {hue turns, saturation} for the hue-tinted skies, whichever style is selected in the settings. */
    static float[] tint(SkySettings s, SkyStyle style) {
        return switch (style) {
            case NEBULA -> SkyTint.shaderTint(s.nebulaHue, s.nebulaSaturation, SkySettings.NEBULA_BASE_HUE);
            case CAUSTICS -> SkyTint.shaderTint(s.causticsHue, s.causticsSaturation, SkySettings.CAUSTICS_BASE_HUE);
            case LIGHTNING -> SkyTint.shaderTint(s.lightningHue, s.lightningSaturation, SkySettings.LIGHTNING_BASE_HUE);
            default -> new float[] {0f, 1f};
        };
    }
}
