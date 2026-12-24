package dev.felle.visuals.nativeshader;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.felle.visuals.lighting.SunShadows;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/** Contact shade at half size, glow at quarter size, a wide glow at a sixteenth, and one full-size pass that puts everything together. */
final class NativePost {
    private static final Supplier<String> LABEL = () -> "FClient Shaders";
    // Nothing in a scratch target survives the pass, so a tiled GPU need not load it first.
    private static final Optional<Vector4fc> CLEAR = Optional.of(new Vector4f());
    private static RenderPipeline occlusion, glow, shafts, down, blurX, blurY, composite;

    private static GpuTexture scene, shade, glowA, glowB, wideA, wideB;
    private static GpuTextureView sceneView, shadeView, glowViewA, glowViewB, wideViewA, wideViewB;
    private static int width, height;

    private NativePost() {}

    static void registerPipelines() {
        if (composite != null) return;
        occlusion = pipeline("occlusion", GpuFormat.RG16_FLOAT, "SceneDepth");
        glow = pipeline("glow", GpuFormat.RGBA8_UNORM, "SceneDepth", "Scene");
        shafts = pipeline("glow", true, GpuFormat.RGBA8_UNORM, "SceneDepth", "Scene", "ShadowMap");
        down = pipeline("down", GpuFormat.RGBA8_UNORM, "Scene");
        blurX = pipeline("blur_x", GpuFormat.RGBA8_UNORM, "Scene");
        blurY = pipeline("blur_y", GpuFormat.RGBA8_UNORM, "Scene");
        composite = pipeline("composite", GpuFormat.RGBA8_UNORM, "SceneDepth", "Scene", "OcclusionTex", "GlowTex", "WideTex");
    }

    private static RenderPipeline pipeline(String pass, GpuFormat format, String... textures) { return pipeline(pass, false, format, textures); }

    private static RenderPipeline pipeline(String pass, boolean volume, GpuFormat format, String... textures) {
        var layout = BindGroupLayout.builder().withUniform("NativeShaderData", UniformType.UNIFORM_BUFFER);
        if (volume) layout.withUniform("ShadowData", UniformType.UNIFORM_BUFFER);
        for (String texture : textures) layout.withUniform(texture, UniformType.COMBINED_IMAGE_SAMPLER);
        var builder = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/native_" + pass + (volume ? "_shafts" : "")))
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/fullscreen"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/native_post"))
            .withShaderDefine("NATIVE_" + pass.toUpperCase(java.util.Locale.ROOT))
            .withBindGroupLayout(layout.build()).withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withDepthStencilState(Optional.empty()).withCull(false)
            .withColorTargetState(new ColorTargetState(Optional.empty(), format, ColorTargetState.WRITE_ALL));
        if (volume) builder.withShaderDefine("NATIVE_VOLUME");
        var pipeline = builder.build();
        RenderPipelines.registerOptional(pipeline);
        return pipeline;
    }

    static void render(GpuBufferSlice data, NativeShaderFrame frame, boolean volume) {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var depth = target.getDepthTextureView();
        if (depth == null || target.width < 1 || target.height < 1) return;
        registerPipelines();
        boolean shaded = frame.values[NativeShaderFrame.OCCLUSION] > 0f;
        boolean glowing = frame.values[NativeShaderFrame.GLOW] + frame.values[NativeShaderFrame.GLOW + 2] > 0f;
        boolean wide = glowing && frame.values[NativeShaderFrame.GLOW + 3] > 0f;
        prepare(target.width, target.height, shaded, glowing, wide);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(target.getColorTexture(), scene, 0, 0, 0, 0, 0, width, height);
        if (shaded) draw(encoder, occlusion, shadeView, CLEAR, data, depth, null, null, null, null);
        if (glowing) {
            draw(encoder, volume && SunShadows.casting() ? shafts : glow, glowViewA, CLEAR, data, depth, sceneView, null, null, null);
            draw(encoder, blurX, glowViewB, CLEAR, data, null, glowViewA, null, null, null);
            draw(encoder, blurY, glowViewA, CLEAR, data, null, glowViewB, null, null, null);
        }
        if (wide) {
            draw(encoder, down, wideViewA, CLEAR, data, null, glowViewA, null, null, null);
            draw(encoder, blurX, wideViewB, CLEAR, data, null, wideViewA, null, null, null);
            draw(encoder, blurY, wideViewA, CLEAR, data, null, wideViewB, null, null, null);
        }
        // An unused texture still needs something bound. The strengths in the block keep it from being read.
        draw(encoder, composite, target.getColorTextureView(), Optional.empty(), data, depth, sceneView,
            shaded ? shadeView : sceneView, glowing ? glowViewA : sceneView, wide ? wideViewA : sceneView);
    }

    private static void draw(CommandEncoder encoder, RenderPipeline pipeline, GpuTextureView output, Optional<Vector4fc> clear, GpuBufferSlice data,
                             GpuTextureView depth, GpuTextureView color, GpuTextureView occlusionInput, GpuTextureView glowInput, GpuTextureView wideInput) {
        var samplers = RenderSystem.getSamplerCache();
        try (var pass = encoder.createRenderPass(LABEL, output, clear)) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            pass.setUniform("NativeShaderData", data);
            if (depth != null) pass.setUniform("SceneDepth", depth, samplers.getClampToEdge(FilterMode.NEAREST));
            if (color != null) pass.setUniform("Scene", color, samplers.getClampToEdge(FilterMode.LINEAR));
            if (occlusionInput != null) pass.setUniform("OcclusionTex", occlusionInput, samplers.getClampToEdge(FilterMode.NEAREST));
            if (glowInput != null) pass.setUniform("GlowTex", glowInput, samplers.getClampToEdge(FilterMode.LINEAR));
            if (wideInput != null) pass.setUniform("WideTex", wideInput, samplers.getClampToEdge(FilterMode.LINEAR));
            if (pipeline == shafts) SunShadows.bindMap(pass);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void prepare(int w, int h, boolean shaded, boolean glowing, boolean wide) {
        if (w != width || h != height) reset();
        width = w; height = h;
        if (scene == null) {
            scene = texture("scene", GpuFormat.RGBA8_UNORM, w, h, GpuTexture.USAGE_COPY_DST);
            sceneView = RenderSystem.getDevice().createTextureView(scene);
        }
        if (shaded && shade == null) {
            shade = texture("contact shade", GpuFormat.RG16_FLOAT, (w + 1) / 2, (h + 1) / 2, GpuTexture.USAGE_RENDER_ATTACHMENT);
            shadeView = RenderSystem.getDevice().createTextureView(shade);
        } else if (!shaded) releaseShade();
        if (glowing && glowA == null) {
            glowA = texture("glow A", GpuFormat.RGBA8_UNORM, (w + 3) / 4, (h + 3) / 4, GpuTexture.USAGE_RENDER_ATTACHMENT);
            glowViewA = RenderSystem.getDevice().createTextureView(glowA);
            glowB = texture("glow B", GpuFormat.RGBA8_UNORM, (w + 3) / 4, (h + 3) / 4, GpuTexture.USAGE_RENDER_ATTACHMENT);
            glowViewB = RenderSystem.getDevice().createTextureView(glowB);
        } else if (!glowing) releaseGlow();
        if (wide && wideA == null) {
            wideA = texture("wide glow A", GpuFormat.RGBA8_UNORM, (w + 15) / 16, (h + 15) / 16, GpuTexture.USAGE_RENDER_ATTACHMENT);
            wideViewA = RenderSystem.getDevice().createTextureView(wideA);
            wideB = texture("wide glow B", GpuFormat.RGBA8_UNORM, (w + 15) / 16, (h + 15) / 16, GpuTexture.USAGE_RENDER_ATTACHMENT);
            wideViewB = RenderSystem.getDevice().createTextureView(wideB);
        } else if (!wide) releaseWide();
    }

    private static GpuTexture texture(String label, GpuFormat format, int w, int h, int usage) {
        return RenderSystem.getDevice().createTexture("FClient Shaders " + label, usage | GpuTexture.USAGE_TEXTURE_BINDING, format, w, h, 1, 1);
    }

    private static void releaseShade() {
        if (shadeView != null) { shadeView.close(); shadeView = null; }
        if (shade != null) { shade.close(); shade = null; }
    }

    private static void releaseGlow() {
        if (glowViewA != null) { glowViewA.close(); glowViewA = null; }
        if (glowA != null) { glowA.close(); glowA = null; }
        if (glowViewB != null) { glowViewB.close(); glowViewB = null; }
        if (glowB != null) { glowB.close(); glowB = null; }
    }

    private static void releaseWide() {
        if (wideViewA != null) { wideViewA.close(); wideViewA = null; }
        if (wideA != null) { wideA.close(); wideA = null; }
        if (wideViewB != null) { wideViewB.close(); wideViewB = null; }
        if (wideB != null) { wideB.close(); wideB = null; }
    }

    static void reset() {
        releaseWide();
        releaseShade();
        releaseGlow();
        if (sceneView != null) { sceneView.close(); sceneView = null; }
        if (scene != null) { scene.close(); scene = null; }
        width = height = 0;
    }
}
