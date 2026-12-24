package dev.felle.visuals.lighting;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import dev.felle.visuals.FellesVisualsClient;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** A camera-relative orthographic depth pass over resident terrain meshes. */
public final class SunShadows {
    private static final RenderPipeline[][][] variants = new RenderPipeline[2][2][2];
    private static final ObjectArrayList<RenderSection> casters = new ObjectArrayList<>();
    private static DynamicGpuData casterUniforms;

    public static DynamicGpuData terrainUniforms() {
        return collecting ? casterUniforms : RenderSystem.getDynamicUniforms();
    }

    /** Terrain alone is kept apart, so moving entities can be redrawn over it without drawing the terrain again. */
    private static GpuTexture terrainDepth, depth;
    private static GpuTextureView terrainView, view;
    private static final long ENTITY_INTERVAL = 8_000_000L;
    private static long lastEntityTime;
    private static boolean castingEntities;
    private static ShadowProjection grid = new ShadowProjection();
    private static DynamicGpuDataStorage<Data> uniforms;
    private static GpuBufferSlice buffer;
    private static DynamicGpuDataStorage<Unlit> unlit;
    private static boolean flip, sunlit;
    private static long lastMapTime;
    private static Vec3 lastCamera;
    private static double lastAngle;
    private static Matrix4f lastProjection;
    private static boolean collecting, casting, receiving, ready, failed;
    private static String status = "Better Shadows · waiting for terrain";
    private static final boolean sodium = FabricLoader.getInstance().isModLoaded("sodium");
    private static final boolean iris = FabricLoader.getInstance().isModLoaded("iris");
    private static boolean packOwnsLighting;
    private static Runnable restoreGamma;
    public static void gammaSuspended(Runnable restore) { restoreGamma = restore; }
    public static void gammaDeactivated() { restoreGamma = null; }

    public static void tick(Minecraft client) {
        if (client.level == null || !(FellesVisualsClient.settings().betterShadows || dev.felle.visuals.nativeshader.NativeShaders.wantsShadows())) {
            if (ready || failed || depth != null || packOwnsLighting) reset();
            packOwnsLighting = false;
            return;
        }
        if (!iris || failed) return;
        try {
            packOwnsLighting = packActive();
            if (packOwnsLighting) suspend("Shader pack controls lighting");
        } catch (ReflectiveOperationException | RuntimeException error) {
            reset();
            failed = true;
            status = "Better Shadows inactive · Iris status unavailable";
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").error("Cannot read Iris shader pack state", error);
        }
    }

    private static Object irisApi;
    private static Method shaderPackActive;

    private SunShadows() {}

    /** True while entities are submitted for the sun's view rather than the camera's. */
    public static boolean castingEntities() { return castingEntities; }
    public static boolean receiving() { return receiving; }
    /** Whether the map holds this frame's sunlight; {@link #receiving()} alone may only mean that leaves are moving. */
    public static boolean casting() { return sunlit; }
    /** The map and its projection for a pass that looks for sunlit air. */
    public static void bindMap(RenderPass pass) {
        pass.setUniform("ShadowData", buffer);
        pass.setUniform("ShadowMap", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    }
    public static String status() { return status; }
    public static boolean ownsLighting() { return ready && (FellesVisualsClient.settings().betterShadows || dev.felle.visuals.nativeshader.NativeShaders.wantsShadows()); }

    public static void registerPipelines() {
        if (!FellesVisualsClient.settings().betterShadows && !(dev.felle.visuals.nativeshader.NativeShaders.PROFILE.enabled() && dev.felle.visuals.nativeshader.NativeShaders.PROFILE.shadows) && !Boolean.getBoolean("fellesvisuals.eagerPipelines")) {
            return;
        }
        registerPipelinesNow();
    }

    private static void registerPipelinesNow() {
        if (sodium) {
            if (!SodiumSunShadows.registered()) SodiumSunShadows.register();
            return;
        }
        if (variants[0][0][0] != null) return;
        for (int caster = 0; caster < 2; caster++) {
            for (int multi = 0; multi < 2; multi++) {
                for (int cutout = 0; cutout < 2; cutout++) {
                    var layout = BindGroupLayout.builder().withUniform("ShadowData", UniformType.UNIFORM_BUFFER);
                    if (caster == 0 || cutout == 1) layout.withUniform("NativeShaderData", UniformType.UNIFORM_BUFFER);
                    var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/sun_shadow");
                    var builder = RenderPipeline.builder(multi == 1 ? RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET : RenderPipelines.TERRAIN_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sun_shadow_" + caster + multi + cutout))
                        .withVertexShader(shader).withFragmentShader(shader);
                    if (caster == 1) builder.withShaderDefine("SHADOW_CASTER").withCull(false);
                    else {
                        layout.withUniform("ShadowMap", UniformType.COMBINED_IMAGE_SAMPLER);
                        builder.withColorTargetState(ColorTargetState.DEFAULT);
                    }
                    if (cutout == 1) builder.withShaderDefine("ALPHA_CUTOUT", 0.5f);
                    var pipeline = builder.withBindGroupLayout(layout.build()).build();
                    variants[caster][multi][cutout] = pipeline;
                    RenderPipelines.registerOptional(pipeline);
                }
            }
        }
    }

    public static RenderPipeline pipeline(ChunkSectionLayer layer, boolean multi) {
        if (layer.translucent()) return dev.felle.visuals.nativeshader.NativeWater.pipeline(layer, multi);
        if (sodium || (!casting && !receiving)) return layer.pipeline(multi);
        return variants[casting ? 1 : 0][multi ? 1 : 0][layer == ChunkSectionLayer.CUTOUT ? 1 : 0];
    }

    public static void bind(RenderPass pass) {
        if (!casting && !receiving) return;
        pass.setUniform("ShadowData", buffer);
        if (receiving) pass.setUniform("ShadowMap", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    }

    public static ObjectArrayList<RenderSection> casterSections(LevelRenderer renderer) {
        return collecting ? casters : renderer.visibleSections();
    }

    public static void prepare(LevelRenderer renderer, LevelRenderState state, GpuSampler sampler, ChunkSectionsToRender visible) {
        receiving = sunlit = false;
        var settings = FellesVisualsClient.settings();
        if (!(settings.betterShadows || dev.felle.visuals.nativeshader.NativeShaders.wantsShadows())) {
            if (ready || failed || depth != null) reset();
            return;
        }
        if (failed || packOwnsLighting || dev.felle.visuals.nativeshader.NativeShaders.buffer() == null) return;
        boolean initialized = false;
        try {
            if (!sodium && renderer.viewArea() == null) return;
            var sky = state.skyRenderState;
            var quality = settings.shadowQuality;
            ensureResources(quality);
            initialized = ready = true;
            boolean moonlight = Math.cos(sky.sunAngle) <= 0.0;
            double angle = moonlight ? sky.moonAngle : sky.sunAngle;
            double height = Math.cos(angle);
            boolean moonHidden = settings.enabled && (!settings.showMoon || !settings.style.hasMoon());
            double phase = (1.0 + Math.cos((sky.moonPhase == null ? 0 : sky.moonPhase.index()) * Math.PI / 4.0)) * 0.5;
            double contrast = moonlight ? (moonHidden ? 0.0 : 0.52 * phase) : 0.65;
            if (settings.enabled && settings.style == dev.felle.visuals.SkyStyle.OVERCAST) contrast *= 0.30;
            float elevation = (float)Math.clamp((height - 0.008) / 0.22, 0, 1);
            float strength = (float)(contrast * elevation * elevation * (3 - 2 * elevation) * sky.rainBrightness);
            if (sky.skybox != DimensionType.Skybox.OVERWORLD || strength <= 0.001f) {
                status = "Better Shadows · diffuse light";
                return;
            }
            var camera = state.cameraRenderState.pos;
            uniforms.endFrame();
            long now = System.nanoTime();
            if (lastCamera != null && now - lastMapTime < 33_333_333L && lastCamera.distanceToSqr(camera) < 0.25
                    && Math.abs(lastAngle-angle) < 0.5 / quality.resolution) {
                var relative = new Matrix4f(lastProjection).translate((float)(camera.x-lastCamera.x),
                        (float)(camera.y-lastCamera.y),(float)(camera.z-lastCamera.z));
                buffer = uniforms.writeData(new Data(relative,strength,quality.radius));
                if (now - lastEntityTime >= ENTITY_INTERVAL) drawEntities(state,relative,quality,now);
                receiving = ready;
                return;
            }
            var projection = grid.next(camera,angle,quality.radius,quality.resolution);
            buffer = uniforms.writeData(new Data(projection, strength, quality.radius));
            var chunks = visible;
            if (sodium) SodiumCasters.prepare(camera, projection, quality.radius);
            else {
                collect(renderer.viewArea(), camera, projection, quality.radius);
                if (casterUniforms == null) casterUniforms = new DynamicGpuData();
                casterUniforms.reset();
                collecting = true;
                chunks = renderer.prepareChunkRenders(new Matrix4f(), false);
                collecting = false;
            }
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            var target = RenderPassDescriptor.builder(() -> "FellesVisuals sunlight depth")
                    .withDepthAttachment(terrainView, OptionalDouble.of(0)).build();
            try (var pass = encoder.createRenderPass(target)) {
                casting = true;
                RenderSystem.bindDefaultUniforms(pass);
                bind(pass);
                dev.felle.visuals.nativeshader.NativeShaders.bind(pass);
                var atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
                if (sodium) SodiumCasters.draw(pass, sampler, atlas);
                else chunks.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, sampler, atlas, false);
            }
            casting = false;
            drawEntities(state, projection, quality, now);
            lastCamera = camera;
            lastProjection = projection;
            lastMapTime = now;
            lastAngle = angle;
            ready = receiving = true;
            status = "Better Shadows · " + quality.label;
        } catch (RuntimeException failure) {
            reset();
            failed = true;
            status = initialized ? "Better Shadows inactive: GPU shadow draw failed"
                    : "Better Shadows inactive: shadow shader or depth texture unavailable";
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").error("Sunlight shadow pass failed", failure);
        } finally {
            collecting = casting = castingEntities = false;
            casters.clear();
            sunlit = receiving;
            if (ready && !receiving && dev.felle.visuals.nativeshader.NativeShaders.wantsWind()) receiveWithoutSun();
        }
    }

    /** Under a grey sky nothing casts a shadow, but the same shader still moves the leaves. */
    private static void receiveWithoutSun() {
        try {
            if (unlit == null) unlit = new DynamicGpuDataStorageMapped<>("No sunlight", 80, GpuBuffer.USAGE_UNIFORM, 2);
            unlit.endFrame();
            buffer = unlit.writeData(new Unlit(flip = !flip));
            receiving = true;
        } catch (RuntimeException refused) {
            // Leaves that stand still are no reason to lose the frame.
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").debug("No wind without sunlight", refused);
        }
    }

    private record Unlit(boolean turn) implements DynamicGpuDataStorage.DynamicGpuData {
        public void write(ByteBuffer bytes) {
            Std140Builder.intoBuffer(bytes).putMat4f(new Matrix4f()).putVec4(0, 1, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1 : 0, 0);
        }
    }

    private static void drawEntities(LevelRenderState state, Matrix4f projection, ShadowQuality quality, long now) {
        RenderSystem.getDevice().createCommandEncoder()
                .copyTextureToTexture(terrainDepth, depth, 0, 0, 0, 0, 0, quality.resolution, quality.resolution);
        castingEntities = true;
        EntitySunShadows.draw(state, projection, quality, view);
        castingEntities = false;
        lastEntityTime = now;
    }

    private static boolean packActive() throws ReflectiveOperationException {
        if (shaderPackActive == null) {
            var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            irisApi = api.getMethod("getInstance").invoke(null);
            shaderPackActive = api.getMethod("isShaderPackInUse");
        }
        return (boolean)shaderPackActive.invoke(irisApi);
    }

    private static void suspend(String reason) {
        if (depth != null) reset();
        status = reason;
    }

    private static void collect(ViewArea area, Vec3 camera, Matrix4f matrix, int radius) {
        var origin = new BlockPos.MutableBlockPos();
        var center = new org.joml.Vector3f();
        int reach = (int)Math.ceil(2.5 * radius / 16.0) + 1;
        int sx = (int)Math.floor(camera.x / 16), sy = (int)Math.floor(camera.y / 16), sz = (int)Math.floor(camera.z / 16);
        int side = (int)Math.ceil(1.42 * radius / 16.0) + 1;
        for (int x = sx-reach; x <= sx+reach; x++)
            for (int y = Math.max(area.minSectionY(), sy-reach); y <= Math.min(area.maxSectionY(), sy+reach); y++)
                for (int z = sz-side; z <= sz+side; z++) {
                    origin.set(x*16, y*16, z*16);
                    center.set((float)(origin.getX()+8-camera.x), (float)(origin.getY()+8-camera.y), (float)(origin.getZ()+8-camera.z));
                    matrix.transformPosition(center);
                    if (Math.abs(center.x) > 1+14f/radius || Math.abs(center.y) > 1+14f/radius
                            || Math.abs(center.z-0.5f) > 0.5f+3f/radius) continue;
                    var section = area.getRenderSectionAt(origin);
                    if (section != null && section.getRenderOrigin().equals(origin)) casters.add(section);
                }
    }

    private static void ensureResources(ShadowQuality quality) {
        if (view != null && view.getWidth(0) == quality.resolution) return;
        reset();
        var device = RenderSystem.getDevice();
        terrainDepth = device.createTexture("Sunlight terrain depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC,
                GpuFormat.D32_FLOAT, quality.resolution, quality.resolution, 1, 1);
        terrainView = device.createTextureView(terrainDepth);
        depth = device.createTexture("Sunlight depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                GpuFormat.D32_FLOAT, quality.resolution, quality.resolution, 1, 1);
        view = device.createTextureView(depth);
        uniforms = new DynamicGpuDataStorageMapped<>("Sunlight projection", 80, GpuBuffer.USAGE_UNIFORM, 2);
        if (sodium) {
            if (!SodiumSunShadows.registered()) SodiumSunShadows.register();
            SodiumSunShadows.compile();
            return;
        }
        if (variants[0][0][0] == null) registerPipelinesNow();
        for (var group : variants) for (var layer : group) for (var pipeline : layer)
            RenderSystem.getCompiledPipeline(pipeline);
    }

    public static void reset() {
        receiving = casting = collecting = ready = failed = sunlit = false;
        if (unlit != null) { unlit.close(); unlit = null; }
        lastCamera = null;
        grid = new ShadowProjection();
        if (restoreGamma != null) {
            var restore = restoreGamma;
            restoreGamma = null;
            restore.run();
        }
        EntitySunShadows.reset();
        if (casterUniforms != null) { casterUniforms.close(); casterUniforms = null; }
        if (sodium) SodiumCasters.reset();
        if (uniforms != null) uniforms.close();
        if (view != null) view.close();
        if (depth != null) depth.close();
        if (terrainView != null) terrainView.close();
        if (terrainDepth != null) terrainDepth.close();
        terrainView = null;
        terrainDepth = null;
        uniforms = null;
        view = null;
        depth = null;
        buffer = null;
        status = "Better Shadows · waiting for terrain";
    }

    private record Data(Matrix4f matrix, float strength, float radius) implements DynamicGpuDataStorage.DynamicGpuData {
        public void write(ByteBuffer bytes) {
            Std140Builder.intoBuffer(bytes).putMat4f(matrix).putVec4(strength, radius, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1 : 0, 0);
        }
    }
}
