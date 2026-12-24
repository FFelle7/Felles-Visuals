package dev.felle.visuals.nativeshader;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;

/**
 * The solid world as water sees it. A pass cannot read the image it draws into, so the main pass is ended once everything
 * solid is in it, its depth (and for scene reflections its picture) is copied, and a second pass on the same target
 * carries on with everything translucent.
 */
public final class NativeWaterScene {
    private static final Supplier<String> LABEL = () -> "FClient Shaders water";
    private static GpuTexture depth, scene;
    private static GpuTextureView depthView, sceneView;
    private static boolean bound;

    private NativeWaterScene() {}

    static boolean bound() { return bound; }

    /** Draws the translucent half of the world, in {@code solid} itself or in a pass of its own after it. */
    public static void draw(RenderPass solid, Consumer<RenderPass> translucents) {
        if (!NativeShaders.wantsWaterScene()) { translucents.accept(solid); return; }
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        boolean picture = NativeShaders.PROFILE.mirror(), ready = false;
        try {
            // Anything that can fail for want of memory happens while the first pass can still be used.
            allocate(target.getColorTexture(), target.getDepthTexture(), target.width, target.height, picture);
            ready = true;
        } catch (RuntimeException error) { NativeShaders.fail(error); }
        if (!ready) { translucents.accept(solid); return; }

        // Closing twice does nothing, so the caller may close it again.
        solid.close();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(target.getDepthTexture(), depth, 0, 0, 0, 0, 0, target.width, target.height);
        if (picture) encoder.copyTextureToTexture(target.getColorTexture(), scene, 0, 0, 0, 0, 0, target.width, target.height);
        try (var pass = encoder.createRenderPass(LABEL, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            NativeShaders.bind(pass);
            var samplers = RenderSystem.getSamplerCache();
            pass.setUniform("WaterDepth", depthView, samplers.getClampToEdge(FilterMode.NEAREST));
            // Something has to be bound. Without scene reflections the shader never reads it.
            pass.setUniform("WaterScene", picture ? sceneView : depthView, samplers.getClampToEdge(picture ? FilterMode.LINEAR : FilterMode.NEAREST));
            bound = true;
            translucents.accept(pass);
        } finally { bound = false; }
    }

    private static void allocate(GpuTexture color, GpuTexture solid, int width, int height, boolean picture) {
        if (depth != null && (depth.getWidth(0) != width || depth.getHeight(0) != height || depth.getFormat() != solid.getFormat())) reset();
        if (depthView == null) {
            depth = texture("water depth", solid, width, height);
            depthView = RenderSystem.getDevice().createTextureView(depth);
        }
        if (picture && sceneView == null) {
            scene = texture("water scene", color, width, height);
            sceneView = RenderSystem.getDevice().createTextureView(scene);
        } else if (!picture) releaseScene();
    }

    private static GpuTexture texture(String label, GpuTexture like, int width, int height) {
        return RenderSystem.getDevice().createTexture("FClient Shaders " + label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            like.getFormat(), width, height, 1, 1);
    }

    private static void releaseScene() {
        if (sceneView != null) { sceneView.close(); sceneView = null; }
        if (scene != null) { scene.close(); scene = null; }
    }

    static void reset() {
        releaseScene();
        if (depthView != null) { depthView.close(); depthView = null; }
        if (depth != null) { depth.close(); depth = null; }
    }
}
