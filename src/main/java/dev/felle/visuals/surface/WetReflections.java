package dev.felle.visuals.surface;

import net.minecraft.client.renderer.RenderPipelines;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/**
 * Wet ground reflecting the world. Reflections are traced through the finished frame's colour and depth at half
 * resolution, then blended onto just the ground the rain has wet. Half resolution both saves most of the cost and
 * gives the soft, broken-up look of a wet surface rather than a mirror. Costs nothing while the ground is dry.
 */
public final class WetReflections {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(TRACE);
        RenderPipelines.registerOptional(COMPOSITE);
        PuddleRenderer.registerPipelines();
    }

    private static final RenderPipeline TRACE = pipeline("wet_reflection_trace", ColorTargetState.DEFAULT, false);
    private static final RenderPipeline COMPOSITE = pipeline("wet_reflection_composite", new ColorTargetState(BlendFunction.TRANSLUCENT), true);
    /** One object per pass: the uniform storage skips a write when it is handed the same object twice. */
    private static final Data TRACE_DATA = new Data(), COMPOSITE_DATA = new Data();
    private static final Data[] PASSES = {TRACE_DATA, COMPOSITE_DATA};
    private static final ByteBuffer GRID_BYTES = ByteBuffer.allocateDirect(SurfaceMemory.gridSide() * SurfaceMemory.gridSide() * 4);
    private static DynamicGpuDataStorage<Data> uniforms;
    private static GpuTexture half, grid;
    private static GpuTextureView halfView, gridView;
    private static int width, height;
    private static long uploadedVersion = -1;

    private WetReflections() {}

    private static RenderPipeline pipeline(String name, ColorTargetState color, boolean composite) {
        var builder = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/fullscreen"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/wet_reflection"))
            .withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("SceneColor", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("WetGrid", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Traced", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("WetData", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withDepthStencilState(Optional.empty())
            .withColorTargetState(color).withCull(false);
        if (composite) builder.withShaderDefine("COMPOSITE");
        return builder.build();
    }

    public static void render(LevelRenderContext context) {
        var s = FellesVisualsClient.settings();
        if (!s.wetReflections || !s.surfaceMemory || s.wetReflectionStrength <= 0f || SurfaceMemory.wetness() <= 0f) {
            if (half != null) release();
            return;
        }
        if (SurfaceMemory.wetness() < 0.015f) return;
        var camera = context.levelState().cameraRenderState;
        Matrix4f projection = PremiumSkyRenderer.arenaProjectionCopy();
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (camera == null || camera.pos == null || camera.viewRotationMatrix == null || projection == null || target.width < 2 || target.height < 2
            || target.getDepthTextureView() == null) return;
        try {
            prepare(target.width, target.height);
            if (uniforms == null) uniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals wet reflections", 208, GpuBuffer.USAGE_UNIFORM, 2);
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            if (SurfaceMemory.gridVersion() != uploadedVersion) {
                uploadedVersion = SurfaceMemory.gridVersion();
                GRID_BYTES.clear();
                SurfaceMemory.writeGrid(GRID_BYTES);
                GRID_BYTES.flip();
                encoder.writeToTexture(grid, GRID_BYTES, 0, 0, 0, 0, SurfaceMemory.gridSide(), SurfaceMemory.gridSide());
            }
            Matrix4f viewProjection = projection.mul(camera.viewRotationMatrix);
            float rain = Minecraft.getInstance().level == null ? 0f : Minecraft.getInstance().level.getRainLevel(1f);
            float time = (float) dev.felle.visuals.WorldEffectClock.seconds();
            TRACE_DATA.inverse.set(viewProjection).invert();
            COMPOSITE_DATA.inverse.set(TRACE_DATA.inverse);
            for (Data data : PASSES) {
                data.viewProjection.set(viewProjection);
                data.gridX = (float) (camera.pos.x - SurfaceMemory.gridMinX());
                data.gridY = (float) (camera.pos.y - SurfaceMemory.gridBaseY());
                data.gridZ = (float) (camera.pos.z - SurfaceMemory.gridMinZ());
                data.originX = Math.floorMod(SurfaceMemory.gridMinX(), 4096);
                data.originZ = Math.floorMod(SurfaceMemory.gridMinZ(), 4096);
                data.strength = s.wetReflectionStrength;
                data.coverage = s.puddleCoverage;
                data.rain = rain;
                data.time = time;
            }
            TRACE_DATA.outWidth = Math.max(1, width / 2); TRACE_DATA.outHeight = Math.max(1, height / 2);
            COMPOSITE_DATA.outWidth = width; COMPOSITE_DATA.outHeight = height;
            draw(encoder, RenderSystem.getCompiledPipeline(TRACE), TRACE_DATA, target.getColorTextureView(), target.getDepthTextureView(), gridView, halfView);
            draw(encoder, RenderSystem.getCompiledPipeline(COMPOSITE), COMPOSITE_DATA, halfView, target.getDepthTextureView(), halfView, target.getColorTextureView());
        } finally {
            if (uniforms != null) uniforms.endFrame();
        }
    }

    private static void draw(CommandEncoder encoder, CompiledRenderPipeline pipeline, Data data, GpuTextureView scene, GpuTextureView depth, GpuTextureView traced, GpuTextureView output) {
        var buffer = uniforms.writeData(data);
        var samplers = RenderSystem.getSamplerCache();
        try (var pass = encoder.createRenderPass(() -> "FellesVisuals wet reflections", output, Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.setUniform("SceneColor", scene, samplers.getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("SceneDepth", depth, samplers.getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("WetGrid", gridView, samplers.getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("Traced", traced, samplers.getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("WetData", buffer);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void prepare(int w, int h) {
        if (w == width && h == height && halfView != null) return;
        release();
        width = w; height = h;
        var device = RenderSystem.getDevice();
        half = device.createTexture("FellesVisuals wet reflections", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, Math.max(1, w / 2), Math.max(1, h / 2), 1, 1);
        halfView = device.createTextureView(half);
        grid = device.createTexture("FellesVisuals wet ground", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, SurfaceMemory.gridSide(), SurfaceMemory.gridSide(), 1, 1);
        gridView = device.createTextureView(grid);
        uploadedVersion = -1;
    }

    private static void release() {
        if (halfView != null) { halfView.close(); halfView = null; }
        if (half != null) { half.close(); half = null; }
        if (gridView != null) { gridView.close(); gridView = null; }
        if (grid != null) { grid.close(); grid = null; }
        width = height = 0;
    }

    /** Resource reload retries after a failure. */
    public static void reset() {
        release();
        if (uniforms != null) { uniforms.close(); uniforms = null; }
    }

    private static final class Data implements DynamicGpuDataStorage.DynamicGpuData {
        final Matrix4f viewProjection = new Matrix4f(), inverse = new Matrix4f();
        float gridX, gridY, gridZ, originX, originZ, strength, coverage, rain, time;
        int outWidth, outHeight;

        @Override public void write(ByteBuffer buffer) {
            Std140Builder.intoBuffer(buffer)
                .putMat4f(viewProjection)
                .putMat4f(inverse)
                .putVec4(gridX, gridY, gridZ, SurfaceMemory.gridSide())
                .putVec4(strength, coverage, rain, time)
                .putVec4(outWidth, outHeight, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1f : 0f, SurfaceMemory.gridRadius())
                .putVec4(originX, originZ, 0f, 0f);
        }
    }
}
