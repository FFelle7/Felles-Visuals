package dev.felle.visuals.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.felle.visuals.SkyStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * The real procedural sky, live, behind the main menu: a virtual camera looks just above the horizon and drifts
 * slowly round, so the shader's own clouds, aurora and stars do the animating.
 */
public final class MenuSky {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "dynamic/menu_sky");
    private static Target target;
    private static boolean broken;
    private static long lastNanos;
    private static double seconds;

    private MenuSky() {}

    private static final class Target extends AbstractTexture {
        final int width, height;

        Target(int width, int height) {
            this.width = width;
            this.height = height;
            var device = RenderSystem.getDevice();
            texture = device.createTexture("FellesVisuals menu sky", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            try {
                textureView = device.createTextureView(texture);
                sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, false);
            } catch (RuntimeException error) {
                close();
                throw error;
            }
        }

        @Override public void close() {
            if (textureView != null) { textureView.close(); textureView = null; }
            if (texture != null) { texture.close(); texture = null; }
        }
    }

    /**
     * What the menu shows: a sky style, the sun's angle (radians, pi = midnight), how far above the horizon the view
     * looks (degrees), how quickly it sways (0 = still), a brightness factor and whether clouds are drawn.
     */
    public record View(SkyStyle style, float sunAngle, float tilt, float motion, float brightness, boolean clouds) {}

    /**
     * Renders the view and draws it over the whole screen. {@code lookX, lookY} (-0.5..0.5) turn the camera a
     * little toward the mouse. Returns false when the sky cannot be drawn (a world is loaded, or the shader failed).
     */
    public static boolean draw(GuiGraphicsExtractor g, View view, int guiWidth, int guiHeight, float lookX, float lookY, float alpha) {
        Minecraft mc = Minecraft.getInstance();
        if (broken || mc.level != null) return false;
        var window = mc.getWindow();
        int width = Math.max(16, window.getWidth()), height = Math.max(16, window.getHeight());
        if (target == null || target.width != width || target.height != height) {
            if (target != null) mc.getTextureManager().release(TEXTURE);
            try {
                target = new Target(width, height);
            } catch (RuntimeException error) {
                broken = true;
                return false;
            }
            mc.getTextureManager().register(TEXTURE, target);
        }
        long now = System.nanoTime();
        if (lastNanos != 0) seconds += Math.min(0.1, (now - lastNanos) / 1e9) * view.motion();
        lastNanos = now;

        // Facing north, where the aurora styles hang their lights, swaying slowly rather than turning away from
        // them, and looking up by the chosen tilt so the horizon sits low and the sky fills the screen.
        float yaw = (float) Math.toRadians(180 + 22 * Math.sin(seconds * 0.035) + lookX * 6), pitch = (float) Math.toRadians(view.tilt() - lookY * 4);
        Quaternionf rotation = new Quaternionf().rotationYXZ((float) Math.PI - yaw, pitch, 0f);
        Matrix4f camera = new Matrix4f().rotation(rotation.conjugate(new Quaternionf()));
        // The GUI samples render targets upside down, so the sky is rendered mirrored to come out upright.
        Matrix4f inverse = new Matrix4f().scaling(1f, -1f, 1f)
            .mul(new Matrix4f().perspective((float) Math.toRadians(75), width / (float) height, 0.05f, 1000f)).mul(camera).invert();
        float sunAngle = view.sunAngle(), day = Math.clamp((float) Math.cos(sunAngle) * 2.2f + 0.4f, 0f, 1f);
        if (!PremiumSkyRenderer.renderMenu(target.getTextureView(), width, height, view.style(), inverse, (float) seconds, sunAngle, day,
                view.brightness(), view.clouds())) {
            broken = true;
            return false;
        }
        int color = (Math.round(Math.clamp(alpha, 0f, 1f) * 255) << 24) | 0xFFFFFF;
        g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, 0, 0, guiWidth, guiHeight, width, height, width, height, color);
        return true;
    }
}
