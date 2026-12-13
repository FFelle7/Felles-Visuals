package dev.felle.visuals.ambience;

import net.minecraft.client.renderer.RenderPipelines;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.resources.Identifier;

/**
 * Fullscreen passes after the world (before the hand and HUD): heat haze, the underwater wobble, colour grading
 * and a soft bloom. Copies the scene once; when bloom is on, a bright-pass and one blur round run at quarter
 * resolution; then everything is composited back.
 */
public final class AmbiencePost {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(PIPELINE);
        RenderPipelines.registerOptional(HISTORY_PIPELINE);
    }

    private static final int COPY = 0, COMPOSITE = 1, BRIGHT = 2, BLUR_X = 3, BLUR_Y = 4;
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/ambience_post"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/ambience_post"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/ambience_post"))
        .withBindGroupLayout(BindGroupLayout.builder().withUniform("Scene", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("BloomTex", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("AmbienceData", UniformType.UNIFORM_BUFFER).build())
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withDepthStencilState(Optional.empty())
        .withColorTargetState(ColorTargetState.DEFAULT).withCull(false).build();

    private static final RenderPipeline HISTORY_PIPELINE = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/motion_history"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/ambience_post"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/ambience_post"))
        .withBindGroupLayout(BindGroupLayout.builder().withUniform("Scene", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("BloomTex", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("AmbienceData", UniformType.UNIFORM_BUFFER).build())
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withDepthStencilState(Optional.empty())
        .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA16_FLOAT, ColorTargetState.WRITE_ALL)).withCull(false).build();

    /** What the current frame should look like; set by the ambience each tick. */
    public static final class Look {
        public float motionX, motionY, temporalMix, motionRadial;
        /** Depth-reprojection shutter scale (shutterSeconds / dt) and axis multipliers. */
        public float depthShutterScale, depthHoriz = 1f, depthVert = 1f;
        /** Motion blur's sharp zone round the crosshair: radius (screen heights) and soft edge. */
        public float clarityRadius, clarityFeather = 0.15f;
        public float edgeGuard, softness;
        public float heat, tintR = 1, tintG = 1, tintB = 1, saturation = 1, contrast = 1, vignette, strength, glow, wobble, bloom;
        /** Shadow lift (added to the darks; a channel may be negative), and a low, distant mist band with its colour. */
        public float liftR, liftG, liftB, mist, mistR = 1, mistG = 1, mistB = 1;
        /** 0: heat haze weighted to the ground near you; 1: only a thin band of distant pixels at the horizon. */
        public float heatBand;
    }

    public static final Look TARGET = new Look();
    private static final Look current = new Look();
    private static final Data[] passData = new Data[8];
    private static DynamicGpuDataStorage<Data> uniforms;
    private static GpuTexture texture, bloomA, bloomB, historyA, historyB;
    private static GpuTextureView view, bloomViewA, bloomViewB, historyViewA, historyViewB;
    private static boolean historyValid;
    private static int width, height, bloomWidth, bloomHeight;
    private static boolean failed;
    private static long lastNanos;
    private static final org.joml.Matrix4f currViewProj = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f invCurrViewProj = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f prevViewProj = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f reprojectMat = new org.joml.Matrix4f();
    private static double prevCamX, prevCamY, prevCamZ;
    private static Object prevCamLevel;
    private static boolean hasPrevViewProj, reprojectValid;

    static {
        for (int i = 0; i < passData.length; i++) passData[i] = new Data();
    }

    private AmbiencePost() {}

    public static void render() {
        render(null);
    }

    public static void render(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext context) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        // Ease toward the target look so biome changes blend over a couple of seconds.
        float k = Math.min(1f, dt * 1.5f);
        current.heat += (TARGET.heat - current.heat) * k;
        current.tintR += (TARGET.tintR - current.tintR) * k; current.tintG += (TARGET.tintG - current.tintG) * k; current.tintB += (TARGET.tintB - current.tintB) * k;
        current.saturation += (TARGET.saturation - current.saturation) * k;
        current.contrast += (TARGET.contrast - current.contrast) * k;
        current.vignette += (TARGET.vignette - current.vignette) * k;
        current.strength += (TARGET.strength - current.strength) * k;
        current.glow += (TARGET.glow - current.glow) * k;
        current.wobble += (TARGET.wobble - current.wobble) * Math.min(1f, dt * 4f);
        current.bloom += (TARGET.bloom - current.bloom) * k;
        current.liftR += (TARGET.liftR - current.liftR) * k; current.liftG += (TARGET.liftG - current.liftG) * k; current.liftB += (TARGET.liftB - current.liftB) * k;
        current.mist += (TARGET.mist - current.mist) * k;
        current.mistR += (TARGET.mistR - current.mistR) * k; current.mistG += (TARGET.mistG - current.mistG) * k; current.mistB += (TARGET.mistB - current.mistB) * k;
        current.heatBand += (TARGET.heatBand - current.heatBand) * k;
        updateView();
        dev.felle.visuals.motion.MotionBlur.update(current, dt);
        updateReprojection(context);
        if (current.temporalMix <= 0.00001f) historyValid = false;
        var hdr = dev.felle.visuals.hdr.HdrSettings.CONFIG;
        boolean hdrActive = hdr.enabled && Minecraft.getInstance().level != null;
        boolean bloom = current.bloom > 0.005f && (!hdrActive || hdr.bloomReduction < 0.995f);
        boolean motionActive = current.temporalMix >= 0.00001f || Math.abs(current.motionX) >= 0.00001f
            || Math.abs(current.motionY) >= 0.00001f || current.motionRadial >= 0.00001f
            || (reprojectValid && current.depthShutterScale > 0.0001f);
        if (failed || (current.strength < 0.005f && current.heat < 0.0002f && current.wobble < 0.00005f && !bloom && !hdrActive && !motionActive)) return;
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (target.width < 1 || target.height < 1) return;
        GpuTextureView depthView = target.getDepthTextureView();
        if (depthView == null) reprojectValid = false;
        try {
            CompiledRenderPipeline pipeline = RenderSystem.getCompiledPipeline(PIPELINE);
            prepare(target.width, target.height);
            if (uniforms == null) uniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals ambience post", 256, GpuBuffer.USAGE_UNIFORM, 8);
            float time = (now % 1_000_000_000_000L) / 1e9f;
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            GpuTextureView boundDepth = depthView != null ? depthView : bloomViewA;
            draw(encoder, pipeline, 0, target.getColorTextureView(), bloomViewA, boundDepth, view, COPY, width, height, time, 1f);
            GpuTextureView compositeInput = view;
            if (current.temporalMix > 0.00001f) {
                ensureHistory(width, height);
                // An exponential shutter uses actual elapsed seconds, not a fixed per-frame blend.
                draw(encoder, RenderSystem.getCompiledPipeline(HISTORY_PIPELINE), 7, view, historyValid ? historyViewA : view, boundDepth, historyViewB, 5, width, height, time, 1f);
                GpuTexture t = historyA; historyA = historyB; historyB = t;
                GpuTextureView v = historyViewA; historyViewA = historyViewB; historyViewB = v;
                historyValid = true;
                compositeInput = historyViewA;
            } else historyValid = false;
            if (bloom) {
                draw(encoder, pipeline, 1, view, bloomViewB, boundDepth, bloomViewA, BRIGHT, bloomWidth, bloomHeight, time, 1f);
                // One slightly wider blur keeps a soft halo while avoiding two additional GPU passes.
                draw(encoder, pipeline, 2, bloomViewA, view, boundDepth, bloomViewB, BLUR_X, bloomWidth, bloomHeight, time, 1.8f);
                draw(encoder, pipeline, 3, bloomViewB, view, boundDepth, bloomViewA, BLUR_Y, bloomWidth, bloomHeight, time, 1.8f);
            }
            draw(encoder, pipeline, 6, compositeInput, bloomViewA, boundDepth, target.getColorTextureView(), COMPOSITE, width, height, time, bloom ? 1f : 0f);
        } catch (RuntimeException error) {
            failed = true;
            release();
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").error("Ambience post effects disabled after an error", error);
        } finally {
            if (uniforms != null) uniforms.endFrame();
        }
    }

    /** Where the horizon sits on screen (0 bottom, 1 top), the view's heading and its vertical scale (2 tan(fov/2)). */
    private static float horizonY = 0.5f, heading, viewScale = 1.4f;

    private static void updateView() {
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null) return;
        viewScale = 2f * (float) Math.tan(Math.toRadians(client.options.fov().get()) * 0.5);
        horizonY = Math.clamp(0.5f + (float) Math.tan(Math.toRadians(Math.clamp(player.getXRot(), -89f, 89f))) / viewScale, -2f, 3f);
        heading = (float) Math.toRadians(player.getYRot());
    }

    private static void updateReprojection(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext context) {
        reprojectValid = false;
        var client = Minecraft.getInstance();
        if (context == null || client.level == null) {
            hasPrevViewProj = false;
            return;
        }
        var camera = context.levelState().cameraRenderState;
        var projection = dev.felle.visuals.sky.PremiumSkyRenderer.arenaProjectionCopy();
        if (camera == null || camera.pos == null || camera.viewRotationMatrix == null || projection == null) {
            hasPrevViewProj = false;
            return;
        }
        currViewProj.set(projection).mul(camera.viewRotationMatrix);
        double cx = camera.pos.x, cy = camera.pos.y, cz = camera.pos.z;
        double dx = cx - prevCamX, dy = cy - prevCamY, dz = cz - prevCamZ;
        boolean jumped = !hasPrevViewProj || prevCamLevel != client.level
            || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 8.0;
        if (!jumped && current.depthShutterScale > 0.0001f) {
            invCurrViewProj.set(currViewProj).invert();
            if (Float.isFinite(invCurrViewProj.m00()) && Float.isFinite(invCurrViewProj.m33())) {
                reprojectMat.set(prevViewProj).translate((float) dx, (float) dy, (float) dz).mul(invCurrViewProj);
                reprojectValid = true;
            }
        }
        prevViewProj.set(currViewProj);
        prevCamX = cx; prevCamY = cy; prevCamZ = cz;
        prevCamLevel = client.level;
        hasPrevViewProj = true;
    }

    private static void draw(CommandEncoder encoder, CompiledRenderPipeline pipeline, int slot, GpuTextureView input, GpuTextureView bloomInput,
                             GpuTextureView depthInput, GpuTextureView output, int mode, int outWidth, int outHeight, float time, float spread) {
        Data data = passData[slot];
        data.mode = mode; data.time = time; data.width = outWidth; data.height = outHeight; data.spread = spread;
        data.look = current;
        data.reprojectValid = reprojectValid && mode == COMPOSITE;
        var buffer = uniforms.writeData(data);
        try (var pass = encoder.createRenderPass(() -> "FellesVisuals ambience post", output, Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.setUniform("Scene", input, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("BloomTex", bloomInput, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("SceneDepth", depthInput, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("AmbienceData", buffer);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void prepare(int w, int h) {
        if (w == width && h == height && view != null) return;
        release();
        width = w; height = h;
        bloomWidth = Math.max(1, w / 4); bloomHeight = Math.max(1, h / 4);
        var device = RenderSystem.getDevice();
        int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
        texture = device.createTexture("FellesVisuals ambience scene", usage, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
        view = device.createTextureView(texture);
        bloomA = device.createTexture("FellesVisuals bloom A", usage, GpuFormat.RGBA8_UNORM, bloomWidth, bloomHeight, 1, 1);
        bloomViewA = device.createTextureView(bloomA);
        bloomB = device.createTexture("FellesVisuals bloom B", usage, GpuFormat.RGBA8_UNORM, bloomWidth, bloomHeight, 1, 1);
        bloomViewB = device.createTextureView(bloomB);
        historyValid = false;
    }

    private static void ensureHistory(int w, int h) {
        if (historyA != null) return;
        var device = RenderSystem.getDevice();
        int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
        historyA = device.createTexture("FellesVisuals motion history A", usage, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
        historyViewA = device.createTextureView(historyA);
        historyB = device.createTexture("FellesVisuals motion history B", usage, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
        historyViewB = device.createTextureView(historyB);
        historyValid = false;
    }

    private static void release() {
        historyValid = false;
        if (historyViewA != null) { historyViewA.close(); historyViewA = null; }
        if (historyViewB != null) { historyViewB.close(); historyViewB = null; }
        if (historyA != null) { historyA.close(); historyA = null; }
        if (historyB != null) { historyB.close(); historyB = null; }
        if (view != null) { view.close(); view = null; }
        if (texture != null) { texture.close(); texture = null; }
        if (bloomViewA != null) { bloomViewA.close(); bloomViewA = null; }
        if (bloomA != null) { bloomA.close(); bloomA = null; }
        if (bloomViewB != null) { bloomViewB.close(); bloomViewB = null; }
        if (bloomB != null) { bloomB.close(); bloomB = null; }
    }

    private static final class Data implements DynamicGpuDataStorage.DynamicGpuData {
        int mode, width, height;
        float time, spread;
        boolean reprojectValid;
        Look look;

        @Override public void write(ByteBuffer buffer) {
            boolean zZeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
            Std140Builder.intoBuffer(buffer)
                .putVec4(width, height, time, mode)
                .putVec4(look.heat, 1.1f, 9f, look.wobble)
                .putVec4(look.tintR, look.tintG, look.tintB, look.saturation)
                .putVec4(look.contrast, look.vignette, look.strength, look.glow)
                // Bloom: strength (0 on passes that must not add it), bright threshold, weight of white, blur spread.
                .putVec4(mode == COMPOSITE ? look.bloom * spread : look.bloom, 0.5f, 0.35f, spread)
                .putVec4(look.motionX, look.motionY, look.temporalMix, look.motionRadial)
                .putVec4(dev.felle.visuals.hdr.HdrSettings.CONFIG.enabled ? 1f : 0f,
                    dev.felle.visuals.hdr.HdrSettings.CONFIG.exposure,
                    dev.felle.visuals.hdr.HdrSettings.CONFIG.highlights,
                    dev.felle.visuals.hdr.HdrSettings.CONFIG.bloomReduction)
                .putVec4(look.clarityRadius, look.clarityFeather, look.edgeGuard, look.softness)
                .putVec4(look.liftR, look.liftG, look.liftB, 0f)
                .putVec4(look.mistR, look.mistG, look.mistB, look.mist)
                .putVec4(horizonY, heading, viewScale, look.heatBand)
                .putMat4f(reprojectValid ? reprojectMat : currViewProj)
                .putVec4(reprojectValid ? look.depthShutterScale : 0f, zZeroToOne ? 1f : 0f, look.depthHoriz, look.depthVert);
        }
    }
}
