package dev.felle.visuals.sky;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SkyStyle;
import dev.felle.visuals.SkyArt;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.EnumMap;

/** A procedural sky with independent supersampling. Leaves the world's depth attachment untouched. */
public final class PremiumSkyRenderer {
    public static final Identifier ARENA_SKY_TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "dynamic/arena_sky");
    /** The baked cloud noise every sky pipeline samples (tools/sky_noise.py). */
    private static final Identifier NOISE_TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/sky/noise.png");

    /** Loads the noise on first use. Loading uploads it, so this must run before a render pass is opened. */
    static GpuTextureView noiseView() {
        return Minecraft.getInstance().getTextureManager().getTexture(NOISE_TEXTURE).getTextureView();
    }

    static void bindNoise(com.mojang.renderpearl.api.commands.RenderPass pass, GpuTextureView noise) {
        pass.setUniform("SkyNoise", noise, RenderSystem.getSamplerCache().getSampler(
            com.mojang.renderpearl.api.textures.AddressMode.REPEAT, com.mojang.renderpearl.api.textures.AddressMode.REPEAT,
            FilterMode.LINEAR, FilterMode.LINEAR, false));
    }
    /** The reflection texture includes a border for wave-normal distortion at screen edges. */
    public static final float REFLECTION_OVERSCAN = 1.4f;

    // The style is already the fourth component of the per-draw Clock uniform.
    // Projection is draw data. Preserve per-style full-screen shader specialization so
    // high-sample skies never carry branches for the other styles. Only the periodically
    // refreshed hemisphere pass shares a shader. Keep an escape hatch for replacement packs.
    private static final boolean SPECIALIZE = Boolean.getBoolean("fellesvisuals.specializeSkyShaders");

    /** Each sky compiles only the features used by its render pass. */
    private enum SkyPass {
        DIRECT, CACHED, LAYER, REFLECTION, CACHED_REFLECTION, ART;

        private final EnumMap<SkyStyle, RenderPipeline> pipelines = new EnumMap<>(SkyStyle.class);

        private RenderPipeline shared;

        private RenderPipeline pipeline(SkyStyle style) {
            // The six artwork families use the same texture layout and short shading path.
            if (this == ART) {
                if (shared == null) shared = create(null);
                return shared;
            }
            if (!SPECIALIZE) {
                if (this == REFLECTION) return DIRECT.pipeline(style);
                if (this == CACHED_REFLECTION) return CACHED.pipeline(style);
                if (this == LAYER) {
                    if (shared == null) shared = create(null);
                    return shared;
                }
            }
            return pipelines.computeIfAbsent(style, this::create);
        }

        CompiledRenderPipeline compiled(SkyStyle style) {
            return RenderSystem.getCompiledPipeline(pipeline(style));
        }

        private RenderPipeline create(SkyStyle style) {
            var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/premium_sky");
            var layout = BindGroupLayout.builder().withUniform("SkyData", UniformType.UNIFORM_BUFFER)
                .withUniform("SkyNoise", UniformType.COMBINED_IMAGE_SAMPLER);
            var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sky_" + ordinal() + "_" + (style == null ? "shared" : style.ordinal())))
                .withVertexShader(shader).withFragmentShader(shader)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withDepthStencilState(Optional.empty()).withCull(false);
            if (this == ART) builder.withShaderDefine("SKY_ART_ONLY");
            if (this == ART || style != null && SkyArt.supports(style) && this != LAYER) {
                builder.withShaderDefine("SKY_ART");
                layout.withUniform("SkyArtwork", UniformType.COMBINED_IMAGE_SAMPLER);
            }
            if (style != null) builder.withShaderDefine("SKY_STYLE", style.ordinal());
            if (!SPECIALIZE && this != LAYER) builder.withShaderDefine("SHARED_PROJECTION");
            if (this == CACHED || this == CACHED_REFLECTION) {
                builder.withShaderDefine("CLOUD_CACHE_READ");
                layout.withUniform("CloudCache", UniformType.COMBINED_IMAGE_SAMPLER);
            }
            if (this == REFLECTION || this == CACHED_REFLECTION) builder.withShaderDefine("PLANAR_REFLECTION");
            if (this == LAYER) builder.withShaderDefine("CLOUD_CACHE_WRITE");
            return builder.withBindGroupLayout(layout.build()).withColorTargetState(this == LAYER
                ? new ColorTargetState(Optional.empty(), GpuFormat.RGBA16_FLOAT, ColorTargetState.WRITE_ALL)
                : ColorTargetState.DEFAULT).build();
        }
    }

    private static final RenderPipeline RESOLVE_PIPELINE = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sky_supersample_resolve"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/sky_supersample_resolve"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/sky_supersample_resolve"))
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("SkyTexture", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SkyResolveData", UniformType.UNIFORM_BUFFER).build())
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withDepthStencilState(Optional.empty())
        .withColorTargetState(ColorTargetState.DEFAULT)
        .withCull(false)
        .build();

    /** Register the same pipeline objects used for drawing with the initial and subsequent resource loads. */
    public static void registerPipelines() {
        boolean eager = Boolean.getBoolean("fellesvisuals.eagerPipelines");
        var s = FellesVisualsClient.settings();
        if (!eager && !s.enabled) return;
        var styles = eager ? SkyStyle.choices() : java.util.List.of(s.style != null ? s.style : SkyStyle.AZURE);
        boolean useArtwork = !SPECIALIZE && s.style != null && SkyArt.forSky(s.style, s.palette(s.style), s.infernoVortex) != null;
        for (SkyPass pass : SkyPass.values()) {
            if (pass == SkyPass.ART) {
                if (useArtwork || eager && !SPECIALIZE) RenderPipelines.registerOptional(pass.pipeline(null));
                continue;
            }
            if (useArtwork && !eager) continue;
            if (!SPECIALIZE) {
                if (pass == SkyPass.REFLECTION || pass == SkyPass.CACHED_REFLECTION) continue;
                if (pass == SkyPass.LAYER) {
                    RenderPipelines.registerOptional(pass.pipeline(null));
                    continue;
                }
            }
            for (SkyStyle style : styles) {
                if (pass != SkyPass.DIRECT && pass != SkyPass.REFLECTION && !style.usesSkyLayer(1f)) continue;
                RenderPipelines.registerOptional(pass.pipeline(style));
            }
        }
        RenderPipelines.registerOptional(RESOLVE_PIPELINE);
    }

    // mat4 plus twenty vec4s (six of them the sky palette), all naturally aligned for std140.
    private static final int UNIFORM_BYTES = 64 + 20 * 16;
    private static DynamicGpuDataStorage<SkyData> uniforms;
    /** The hub's sky previews draw with slots of their own, never the world sky's. */
    private static DynamicGpuDataStorage<SkyData> thumbnailUniforms;
    private static int generation;
    private static DynamicGpuDataStorage<ResolveData> resolveUniforms;
    private static GpuTexture supersampledTexture;
    private static GpuTextureView supersampledView;
    private static int layoutWidth = -1, layoutHeight = -1, layoutRequestedScale = -1;
    private static int effectiveScale = 1, effectiveWidth, effectiveHeight;
    /** True in the 0x mode: {@link #supersampledView} holds a half-size sky that the resolve pass stretches back up. */
    private static boolean upscaling;
    private static boolean failed;
    private static boolean activeThisFrame;
    private static final SkyStyle[] STYLES = SkyStyle.values();
    private static final CloudCache CLOUD_CACHE = new CloudCache();
    private static boolean cloudCacheFailed;
    private static boolean environmentRequested, environmentContainsSky;
    private static ArenaSkyTexture arenaSkyTexture;
    private static final Matrix4f arenaProjection = new Matrix4f();
    private static boolean hasArenaProjection;
    private static boolean environmentActiveThisFrame, environmentFailed;
    private static long environmentGenerations;
    private static final Vector4f EMPTY_ENVIRONMENT = new Vector4f(0f, 0f, 0f, 0f);
    private static long lastAnimationNanos;
    private static double animationSeconds;

    private PremiumSkyRenderer() {}

    private static final float RAINBOW_SECONDS = 90f, RAINBOW_FADE_SECONDS = 20f;
    private static float rainbowSeconds;

    /** Between levels no prepared floor draw needs the old level's reflected sky. */
    public static void resetLevel() {
        CLOUD_CACHE.close();
        SkyArtTextures.reset();
        lastAnimationNanos = 0;
        rainbowSeconds = 0f;
        activeThisFrame = environmentRequested = environmentContainsSky = environmentActiveThisFrame = false;
        hasArenaProjection = false;
        if (arenaSkyTexture != null) {
            Minecraft.getInstance().getTextureManager().release(ARENA_SKY_TEXTURE);
            arenaSkyTexture = null;
        }
    }

    public static void beginFrame() {
        if (CLOUD_CACHE.ready() && (failed || !FellesVisualsClient.settings().enabled)) CLOUD_CACHE.close();
        activeThisFrame = false;
        environmentActiveThisFrame = false;
        hasArenaProjection = false;
        environmentRequested = false;
        // No sky pass (disabled, underwater, other dimension, or shader fallback) must leave no old sky.
        clearArenaEnvironment();
    }

    /** A shower that has just cleared leaves a rainbow in the Natural sky for a minute and a half. */
    private static float rainbowAfterRain(float rain, float seconds) {
        if (rain > 0.5f) {
            rainbowSeconds = RAINBOW_SECONDS;
            return 0f;
        }
        if (rain < 0.2f) rainbowSeconds = Math.max(0f, rainbowSeconds - seconds);
        return Math.min(1f, rainbowSeconds / RAINBOW_FADE_SECONDS) * (1f - rain * 2f);
    }

    public static Matrix4f arenaProjectionCopy() { return hasArenaProjection ? new Matrix4f(arenaProjection) : null; }

    /** Copies this frame's world projection into {@code into}, or {@code fallback} before the first one. */
    public static void arenaProjection(Matrix4f into, org.joml.Matrix4fc fallback) { into.set(hasArenaProjection ? arenaProjection : fallback); }

    public static void captureArenaProjection(Matrix4f projection) {
        arenaProjection.set(projection);
        hasArenaProjection = true;
    }

    /** Called before arena submissions: prepared render types cache this persistent view before sky rendering. */
    public static void prepareArenaEnvironment() {
        if (environmentRequested) return;
        environmentRequested = true;
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var dimensions = ArenaReflectionDimensions.choose(target.width, target.height,
            RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize(),
            FellesVisualsClient.settings().ironArena ? FellesVisualsClient.settings().arenaReflectionQuality : 1);
        if (arenaSkyTexture != null && arenaSkyTexture.ready()
                && arenaSkyTexture.width == dimensions.width() && arenaSkyTexture.height == dimensions.height()) return;
        ArenaSkyTexture created = new ArenaSkyTexture(dimensions.width(), dimensions.height());
        try {
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(created.getTexture(), EMPTY_ENVIRONMENT);
            Minecraft.getInstance().getTextureManager().register(ARENA_SKY_TEXTURE, created);
            arenaSkyTexture = created;
        } catch (RuntimeException error) {
            created.close();
            throw error;
        }
    }

    public static boolean environmentActiveThisFrame() { return environmentActiveThisFrame; }
    public static long environmentGenerations() { return environmentGenerations; }
    public static int environmentWidth() { return arenaSkyTexture != null && arenaSkyTexture.ready() ? arenaSkyTexture.width : 0; }
    public static int environmentHeight() { return arenaSkyTexture != null && arenaSkyTexture.ready() ? arenaSkyTexture.height : 0; }

    private static void clearArenaEnvironment() {
        if (environmentContainsSky && arenaSkyTexture != null && arenaSkyTexture.ready()) {
            try {
                RenderSystem.getDevice().createCommandEncoder().clearColorTexture(arenaSkyTexture.getTexture(), EMPTY_ENVIRONMENT);
                environmentContainsSky = false;
            } catch (RuntimeException error) {
                if (!environmentFailed) LoggerFactory.getLogger("FellesVisuals").warn("Could not clear arena sky reflection", error);
                environmentFailed = true;
            }
        }
    }

    @FunctionalInterface
    interface ReflectionDraw {
        void draw(ArenaSkyTexture target, Matrix4f inverse, float sampleScale);
    }

    static void drawArenaEnvironment(ReflectionDraw draw) {
        if (environmentFailed || !environmentRequested || arenaSkyTexture == null || !arenaSkyTexture.ready()) return;
        try {
            var camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
            // Expand only the projection's horizontal/vertical focal scales; orientation and perspective
            // offsets remain identical to the visible sky. The shader mirrors each world ray over Y=0.
            // Left-scale both full clip-space rows, preserving bob/skew/asymmetric projection offsets.
            var projection = new Matrix4f().scaling(1f / REFLECTION_OVERSCAN, 1f / REFLECTION_OVERSCAN, 1f)
                .mul(hasArenaProjection ? arenaProjection : camera.projectionMatrix);
            var reflectionInverse = projection.mul(camera.viewRotationMatrix).invert();
            float reflectedSampleScale = arenaSkyTexture.width /
                (Minecraft.getInstance().gameRenderer.mainRenderTarget().width * REFLECTION_OVERSCAN);
            environmentContainsSky = true;
            draw.draw(arenaSkyTexture, reflectionInverse, reflectedSampleScale);
            environmentActiveThisFrame = true;
            environmentGenerations++;
        } catch (RuntimeException error) {
            // A reflection failure must not turn off the visible sky or leave yesterday's clouds on water.
            environmentFailed = true;
            clearArenaEnvironment();
            LoggerFactory.getLogger("FellesVisuals").warn("Arena sky reflection failed; using clear sky fallback until resource reload", error);
        }
    }

    /** Actual rendered scale, including any GPU-size/allocation fallback; updated during sky rendering. */
    /** Actual rendered scale; 0 while the 0x mode draws a half-size sky. */
    public static int effectiveResolutionScale() { return upscaling ? 0 : effectiveScale; }
    public static int effectiveRenderWidth() { return effectiveWidth; }
    public static int effectiveRenderHeight() { return effectiveHeight; }

    /**
     * Under a sky whose look is fixed (night-only scenes), a painted sky or a fixed sky time, distant
     * terrain fades into that sky's own horizon instead of the world's daylight fog.
     */
    public static void applyAlwaysNightFog(Camera camera, ClientLevel level, FogData fog) {
        if (fog == null || camera.getFluidInCamera() != FogType.NONE) return;
        var settings = FellesVisualsClient.settings();
        if (!settings.enabled || failed || level == null || level.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) return;
        float worldAngle = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.skyRenderState.sunAngle;
        float[] color = horizonFog(settings, worldAngle);
        if (color == null) return;
        if (camera.entity() instanceof LivingEntity living
            && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) return;
        fog.color.set(color[0], color[1], color[2], 1f);
        // Under a recoloured sky the far land melts into the haze instead of ending at a line.
        var palette = settings.palette(settings.style);
        boolean hazy = palette != null && palette.repaints() || settings.style == dev.felle.visuals.SkyStyle.NEBULA;
        if (hazy && fog.renderDistanceEnd > 0)
            fog.renderDistanceStart = Math.min(fog.renderDistanceStart, fog.renderDistanceEnd * 0.55f);
    }

    /** The fixed horizon colour world fog takes for these settings, or null to leave the world's fog alone. */
    static float[] horizonFog(dev.felle.visuals.SkySettings settings, float sunAngle) {
        if (!settings.style.fixedLook() && !settings.style.painted() && !settings.fixedTime) return null;
        float[] color = styleFog(settings, settings.style, (float) Math.cos(sunAngle));
        if (settings.style == dev.felle.visuals.SkyStyle.LIGHTNING) {
            float[] tint = settings.styleTint();
            return styleTint(color, tint[0], tint[1]);
        }
        return color;
    }

    /** A sky's horizon colour at a sun height: a repainting preset's own, else the style's. */
    static float[] styleFog(dev.felle.visuals.SkySettings settings, dev.felle.visuals.SkyStyle style, float sunY) {
        if (style == SkyStyle.NEBULA) return SkyArt.nebulaFog(settings.nebulaHue, settings.nebulaSaturation);
        var palette = settings.palette(style);
        return palette != null && palette.repaints() ? palette.horizonColor() : style.fogColor(sunY);
    }

    /** The shader's styleTint in Java: rotate hue by {@code turns} and scale saturation around luminance (YIQ). */
    static float[] styleTint(float[] rgb, float turns, float saturation) {
        if (Math.abs(turns) < 0.0005f && Math.abs(saturation - 1f) < 0.001f) return rgb;
        float y = 0.299f * rgb[0] + 0.587f * rgb[1] + 0.114f * rgb[2];
        float i = 0.596f * rgb[0] - 0.274f * rgb[1] - 0.322f * rgb[2];
        float q = 0.211f * rgb[0] - 0.523f * rgb[1] + 0.312f * rgb[2];
        double a = -turns * 2.0 * Math.PI;
        float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
        float i2 = (i * ca - q * sa) * saturation, q2 = (i * sa + q * ca) * saturation;
        return new float[] {Math.max(y + 0.956f * i2 + 0.621f * q2, 0f), Math.max(y - 0.272f * i2 - 0.647f * q2, 0f),
            Math.max(y - 1.106f * i2 + 1.703f * q2, 0f)};
    }

    public static boolean active() {
        return activeThisFrame && !failed && FellesVisualsClient.settings().enabled
            && Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.skyRenderState.skybox
                == DimensionType.Skybox.OVERWORLD;
    }

    public static boolean render(SkyRenderState sky) {
        activeThisFrame = false;
        var settings = FellesVisualsClient.settings();
        if (!settings.enabled || failed || sky.skybox != DimensionType.Skybox.OVERWORLD) return false;
        var client = Minecraft.getInstance();
        var state = client.gameRenderer.gameRenderState().levelRenderState;
        var camera = state.cameraRenderState;
        if (camera.fogType != FogType.NONE) return false;
        var target = client.gameRenderer.mainRenderTarget();
        if (target.width < 1 || target.height < 1) return false;
        var inverse = SkyViewProjection.inverse(camera);
        try {
            // Obtain the compiled shader before cancelling vanilla: a broken resource pack can fall back.
            if (uniforms == null) {
                uniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals sky", UNIFORM_BYTES, GpuBuffer.USAGE_UNIFORM, 2);
            }
            prepareSupersampling(target.width, target.height, settings.skyResolutionScale);
            CompiledRenderPipeline resolvePipeline = null;
            if (supersampledView != null) {
                try {
                    resolvePipeline = RenderSystem.getCompiledPipeline(RESOLVE_PIPELINE);
                    if (resolveUniforms == null) {
                        resolveUniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals sky resolve", 16, GpuBuffer.USAGE_UNIFORM, 2);
                    }
                } catch (RuntimeException resolveError) {
                    fallBackToNative(target.width, target.height, resolveError);
                }
            }
            long now = System.nanoTime();
            float frameSeconds = lastAnimationNanos == 0 ? 0f : (float) Math.min((now - lastAnimationNanos) / 1_000_000_000.0, 0.1);
            animationSeconds += frameSeconds * settings.animationSpeed;
            lastAnimationNanos = now;
            float time = (float) animationSeconds;
            var skyColor = new Vector3f(sky.skyColor);
            float sunAngle = sky.sunAngle, moonAngle = sky.moonAngle, starAngle = sky.starAngle;
            // Storm inputs: rain/thunder include the client weather override; lightning comes from the scheduler.
            float rain = 1.0f - sky.rainBrightness;
            float thunder = client.level == null ? 0f : client.level.getThunderLevel(1f);
            float[] bolt = dev.felle.visuals.weather.WeatherController.skyLightning();
            float[] tint = settings.styleTint();
            var weather = new Vector4f(rain, thunder, bolt[4], tint[0]);
            var lightning = new Vector4f(bolt[0], bolt[1], bolt[2], bolt[3]);
            // Wind travel wraps far from the origin so float precision holds over long sessions.
            var ambient = new Vector4f(dev.felle.visuals.ambience.BiomeAmbience.skyFog(), settings.stormCloudDepth, dev.felle.visuals.worldcolor.WorldColors.horizonHaze(), rainbowAfterRain(rain, frameSeconds));
            var starsData = new Vector4f(settings.starDensity, settings.starBrightness, settings.starColor, settings.starTwinkle);
            var meteorsData = new Vector4f(settings.meteorFrequency, settings.meteorLength, settings.meteorSpeed, settings.meteorColor);
            var atmos = new Vector4f(settings.mistSky, (float) (dev.felle.visuals.weather.WeatherController.windOffsetX() % 8192.0),
                (float) (dev.felle.visuals.weather.WeatherController.windOffsetZ() % 8192.0), dev.felle.visuals.weather.WeatherController.windStrength());
            var data = new SkyData(inverse, time, sunAngle, rain,
                settings.style.ordinal(), settings.brightness, settings.cloudsEnabled && settings.style.hasClouds() ? settings.cloudCoverage : 0f,
                settings.quality.detailLevel(), settings.quality.cloudSteps(), sky.starBrightness,
                effectiveWidth, effectiveHeight, upscaling ? 0 : effectiveScale, skyColor, settings.auroraColor.ordinal(), moonAngle, sky.moonPhase.index(), starAngle,
                settings.showMoon ? 1f : 0f, new Vector4f(camera.fogData.color).setComponent(3, tint[1]), weather, lightning, atmos, ambient, starsData, meteorsData,
                new Vector4f(dev.felle.visuals.weather.WeatherController.snowfall(), dev.felle.visuals.weather.WeatherController.windDirX(),
                    dev.felle.visuals.weather.WeatherController.windDirZ(), dev.felle.visuals.weather.WeatherController.blizzard()),
                settings.paletteUniforms(settings.style),
                SkyArt.forSky(settings.style, settings.palette(settings.style), settings.infernoVortex), false);
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            CompiledRenderPipeline mainPipeline;
            CloudCache clouds = null;
            boolean useArtwork = !SPECIALIZE && SkyArtTextures.view(data.art) != null;
            if (useArtwork) {
                if (CLOUD_CACHE.ready()) CLOUD_CACHE.close();
                mainPipeline = SkyPass.ART.compiled(null);
            } else if (settings.cloudCache && settings.style.usesSkyLayer(data.coverage()) && !cloudCacheFailed) {
                try {
                    var cachedPipeline = SkyPass.CACHED.compiled(settings.style);
                    CLOUD_CACHE.update(encoder, SkyPass.LAYER.compiled(settings.style), uniforms,
                        data, upscaling ? Math.min(effectiveHeight, 512) : target.height, now, settings.cloudRefreshRate);
                    mainPipeline = cachedPipeline;
                    clouds = CLOUD_CACHE;
                } catch (RuntimeException cacheError) {
                    // The sky itself is fine without the cache: fall back to marching the clouds every frame.
                    cloudCacheFailed = true;
                    CLOUD_CACHE.close();
                    mainPipeline = SkyPass.DIRECT.compiled(settings.style);
                    clouds = null;
                    LoggerFactory.getLogger("FellesVisuals").warn("Cloud cache unavailable; drawing clouds every frame until resource reload", cacheError);
                }
            } else {
                if (CLOUD_CACHE.ready()) CLOUD_CACHE.close();
                mainPipeline = SkyPass.DIRECT.compiled(settings.style);
            }
            try {
                try {
                    drawSky(encoder, mainPipeline, supersampledView == null ? target.getColorTextureView() : supersampledView, clouds, data);
                    if (supersampledView != null) {
                        var resolveBuffer = resolveUniforms.writeData(new ResolveData(target.width, target.height, upscaling ? 0 : effectiveScale));
                        try (var pass = encoder.createRenderPass(() -> "FellesVisuals sky supersample resolve",
                            target.getColorTextureView(), Optional.empty())) {
                            pass.setPipeline(resolvePipeline);
                            pass.setUniform("SkyTexture", supersampledView,
                                RenderSystem.getSamplerCache().getClampToEdge(upscaling ? FilterMode.LINEAR : FilterMode.NEAREST));
                            pass.setUniform("SkyResolveData", resolveBuffer);
                            pass.draw(3, 1, 0, 0);
                        }
                    }
                } catch (RuntimeException supersampleError) {
                    if (supersampledView == null) throw supersampleError;
                    fallBackToNative(target.width, target.height, supersampleError);
                    drawSky(encoder, mainPipeline, target.getColorTextureView(), clouds, data.withResolution(target.width, target.height));
                }
                CloudCache reflectedLayer = clouds;
                drawArenaEnvironment((reflection, reflectedInverse, scale) -> {
                    var pass = useArtwork ? SkyPass.ART : reflectedLayer == null ? SkyPass.REFLECTION : SkyPass.CACHED_REFLECTION;
                    drawSky(encoder, pass.compiled(settings.style), reflection.getTextureView(), reflectedLayer,
                        data.withProjectionAndResolution(reflectedInverse, reflection.width, reflection.height, scale));
                });
            } finally {
                uniforms.endFrame();
                if (resolveUniforms != null) resolveUniforms.endFrame();
            }
            activeThisFrame = true;
            return true;
        } catch (RuntimeException error) {
            failed = true;
            LoggerFactory.getLogger("FellesVisuals").error("Premium sky failed; using vanilla sky until resource reload", error);
            return false;
        }
    }

    public static void reset() {
        if (uniforms != null) { uniforms.close(); uniforms = null; }
        if (thumbnailUniforms != null) { thumbnailUniforms.close(); thumbnailUniforms = null; }
        generation++;
        SkyArtTextures.reset();
        if (resolveUniforms != null) { resolveUniforms.close(); resolveUniforms = null; }
        closeSupersampledTexture();
        CLOUD_CACHE.close();
        cloudCacheFailed = false;
        // Prepared floor draws can still hold this view in the reload-completion frame. It contains only
        // rendered sky, so keep its allocation alive across pack reloads; prepareArenaEnvironment replaces
        // it when the output size or quality changes. Closing it here leaves those draws a deleted GL name.
        clearArenaEnvironment();
        environmentActiveThisFrame = environmentFailed = false;
        environmentGenerations = 0;
        layoutWidth = layoutHeight = layoutRequestedScale = -1;
        upscaling = false;
        effectiveScale = 1;
        effectiveWidth = effectiveHeight = 0;
        failed = false;
        activeThisFrame = false;
        lastAnimationNanos = 0;
    }

    /**
     * Draws {@code style} into {@code output} for the main menu, where there is no world or camera: the caller
     * supplies the view, the time of day ({@code sunAngle}, radians, pi = midnight) and how much daylight there is.
     * Only call this while no world is loaded, so it never shares a frame's uniform slots with the world sky.
     */
    static boolean renderMenu(GpuTextureView output, int width, int height, dev.felle.visuals.SkyStyle style, Matrix4f inverse, float time, float sunAngle, float day,
                              float brightness, boolean clouds) {
        if (failed) return false;
        if (uniforms == null) uniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals sky", UNIFORM_BYTES, GpuBuffer.USAGE_UNIFORM, 2);
        float tint = style == dev.felle.visuals.SkyStyle.NEBULA ? FellesVisualsClient.settings().styleTint()[0] : 0f;
        return renderStill(uniforms, output, width, height, style, inverse, time, sunAngle, day, brightness, clouds,
            new float[] {tint, 1f}, null, 1f, "Menu sky");
    }

    /**
     * Draws one still of {@code style} for the hub's sky previews. It has uniform storage of its own, so it is safe
     * while a world is loaded and the world sky uses its own slots in the same frame. {@code tint} is {hue turns,
     * saturation} for the hue-tinted skies; {@code fog} is the horizon colour of a fixed sky, or null.
     */
    static boolean renderThumbnail(GpuTextureView output, int width, int height, dev.felle.visuals.SkyStyle style, Matrix4f inverse,
                                   float sunAngle, float day, float[] tint, float[] fog) {
        if (failed) return false;
        if (thumbnailUniforms == null) {
            thumbnailUniforms = new DynamicGpuDataStorageMapped<>("FellesVisuals sky previews", UNIFORM_BYTES, GpuBuffer.USAGE_UNIFORM, 2);
        }
        // The menu keeps its moon; previews show the moon only when the setting does.
        float moon = FellesVisualsClient.settings().showMoon ? 1f : 0f;
        return renderStill(thumbnailUniforms, output, width, height, style, inverse, 120f, sunAngle, day, 1f,
            FellesVisualsClient.settings().cloudsEnabled, tint, fog, moon, "Sky preview");
    }

    /** Bumped on resource reload, so previews cached from the old shader are drawn again. */
    static int generation() { return generation; }

    private static boolean renderStill(DynamicGpuDataStorage<SkyData> storage, GpuTextureView output, int width, int height,
                                       dev.felle.visuals.SkyStyle style, Matrix4f inverse, float time, float sunAngle, float day, float brightness,
                                       boolean clouds, float[] tint, float[] fogColor, float moonVisible, String what) {
        try {
            var settings = FellesVisualsClient.settings();
            float night = 1f - day;
            var skyColor = new Vector3f(0.47f, 0.65f, 1.0f).mul(day);
            var fog = fogColor != null ? new Vector4f(fogColor[0], fogColor[1], fogColor[2], tint[1])
                : new Vector4f(0.05f + 0.65f * day, 0.06f + 0.74f * day, 0.08f + 0.92f * day, tint[1]);
            var data = new SkyData(inverse, time, sunAngle, 0f,
                style.ordinal(), settings.brightness * brightness, clouds && style.hasClouds() ? Math.max(settings.cloudCoverage, 0.25f) : 0f,
                settings.quality.detailLevel(), settings.quality.cloudSteps(), night,
                width, height, 1f, skyColor, settings.auroraColor.ordinal(), sunAngle + (float) Math.PI, 0f, sunAngle,
                moonVisible, fog, new Vector4f(0f, 0f, 0f, tint[0]), new Vector4f(), new Vector4f(settings.mistSky, 0f, 0f, 0.2f),
                new Vector4f(0f, settings.stormCloudDepth, 0f, 0f),
                new Vector4f(settings.starDensity, settings.starBrightness, settings.starColor, settings.starTwinkle),
                new Vector4f(settings.meteorFrequency, settings.meteorLength, settings.meteorSpeed, settings.meteorColor),
                new Vector4f(), settings.paletteUniforms(style), SkyArt.forSky(style, settings.palette(style), settings.infernoVortex), false);
            var pipeline = !SPECIALIZE && SkyArtTextures.view(data.art) != null ? SkyPass.ART.compiled(null) : SkyPass.DIRECT.compiled(style);
            drawSky(storage, RenderSystem.getDevice().createCommandEncoder(), pipeline, output, null, data);
            storage.endFrame();
            return true;
        } catch (RuntimeException error) {
            LoggerFactory.getLogger("FellesVisuals").warn("{} failed; using a plain gradient", what, error);
            return false;
        }
    }

    private static void drawSky(CommandEncoder encoder, CompiledRenderPipeline pipeline, GpuTextureView output, CloudCache clouds, SkyData data) {
        drawSky(uniforms, encoder, pipeline, output, clouds, data);
    }

    private static void drawSky(DynamicGpuDataStorage<SkyData> storage, CommandEncoder encoder, CompiledRenderPipeline pipeline,
                                GpuTextureView output, CloudCache clouds, SkyData data) {
        var artwork = SkyArtTextures.view(data.art);
        if (artwork != null) data.art.apply(data.palette);
        var buffer = storage.writeData(data);
        var noise = noiseView();
        try (var pass = encoder.createRenderPass(() -> "FellesVisuals procedural sky", output, Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.setUniform("SkyData", buffer);
            bindNoise(pass, noise);
            if (SkyArt.supports(STYLES[(int)data.style])) {
                pass.setUniform("SkyArtwork", artwork == null ? noise : artwork, RenderSystem.getSamplerCache().getSampler(
                    com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE, com.mojang.renderpearl.api.textures.AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR, true));
            }
            if (clouds != null) pass.setUniform("CloudCache", clouds.view(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void prepareSupersampling(int width, int height, int requestedScale) {
        if (layoutWidth == width && layoutHeight == height && layoutRequestedScale == requestedScale) return;
        closeSupersampledTexture();
        layoutWidth = width;
        layoutHeight = height;
        layoutRequestedScale = requestedScale;
        upscaling = false;
        if (requestedScale == 0) {
            // 0x: the sky is drawn into a half-size texture (a quarter of the pixels) and stretched back over the
            // screen with bilinear filtering by the resolve pass.
            int halfWidth = Math.max(1, (width + 1) / 2), halfHeight = Math.max(1, (height + 1) / 2);
            try {
                var device = RenderSystem.getDevice();
                supersampledTexture = device.createTexture("FellesVisuals half-size sky",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, halfWidth, halfHeight, 1, 1);
                supersampledView = device.createTextureView(supersampledTexture);
                upscaling = true;
                effectiveScale = 1;
                effectiveWidth = halfWidth;
                effectiveHeight = halfHeight;
                return;
            } catch (RuntimeException error) {
                fallBackToNative(width, height, error);
                return;
            }
        }
        var plan = SkyRenderDimensions.nativeSamples(width, height, requestedScale);
        // High-frequency features (stars, sun/moon rims, meteors) are supersampled in linear HDR space directly
        // inside premium_sky.fsh using Screen.w = effectiveScale, while smooth band-limited gradients/clouds run
        // once at native display resolution — eliminating the 236 MiB 4x offscreen target and 16x redundant shading.
        effectiveScale = plan.scale();
        effectiveWidth = width;
        effectiveHeight = height;
    }

    private static void fallBackToNative(int width, int height, RuntimeException error) {
        closeSupersampledTexture();
        upscaling = false;
        effectiveScale = 1;
        effectiveWidth = width;
        effectiveHeight = height;
        LoggerFactory.getLogger("FellesVisuals").warn(
            "Sky supersampling unavailable; using native {}x{} until resize, setting change or resource reload", width, height, error);
    }

    private static void closeSupersampledTexture() {
        if (supersampledView != null) { supersampledView.close(); supersampledView = null; }
        if (supersampledTexture != null) { supersampledTexture.close(); supersampledTexture = null; }
    }

    private record ResolveData(float width, float height, float scale) implements DynamicGpuDataStorage.DynamicGpuData {
        @Override public void write(ByteBuffer buffer) {
            Std140Builder.intoBuffer(buffer).putVec4(width, height, scale, 0);
        }
    }

    record SkyData(Matrix4f inverse, float time, float sunAngle, float rain, float style,
                           float brightness, float coverage, float detail, float steps, float stars,
                           float width, float height, float resolutionScale, Vector3f skyColor, float auroraPalette, float moonAngle, float moonPhase,
                           float starAngle, float moonVisible, Vector4f fogColor, Vector4f weather, Vector4f lightning, Vector4f atmos, Vector4f ambient, Vector4f starsData, Vector4f meteorsData, Vector4f deck, float[] palette, SkyArt art, boolean reflected)
        implements DynamicGpuDataStorage.DynamicGpuData {
        private SkyData withResolution(float width, float height) {
            return new SkyData(inverse, time, sunAngle, rain, style, brightness, coverage, detail, steps, stars,
                width, height, 1f, skyColor, auroraPalette, moonAngle, moonPhase, starAngle, moonVisible, fogColor, weather, lightning, atmos, ambient, starsData, meteorsData, deck, palette, art, reflected);
        }
        private SkyData withProjectionAndResolution(Matrix4f projectionInverse, float width, float height, float sampleScale) {
            return new SkyData(projectionInverse, time, sunAngle, rain, style, brightness, coverage, detail, steps, stars,
                width, height, sampleScale, skyColor, auroraPalette, moonAngle, moonPhase, starAngle, moonVisible, fogColor, weather, lightning, atmos, ambient, starsData, meteorsData, deck, palette, art, true);
        }
        @Override public void write(ByteBuffer buffer) {
            var builder = Std140Builder.intoBuffer(buffer).putMat4f(inverse)
                .putVec4(time, sunAngle, rain, style)
                .putVec4(brightness, coverage, detail, steps)
                .putVec4(width, height, stars, resolutionScale)
                .putVec4(skyColor.x, skyColor.y, skyColor.z, auroraPalette)
                .putVec4(moonAngle, moonPhase, starAngle, moonVisible)
                .putVec4(fogColor)
                .putVec4(weather)
                .putVec4(lightning)
                .putVec4(atmos)
                .putVec4(ambient)
                .putVec4(starsData)
                .putVec4(meteorsData)
                .putVec4(deck);
            for (int i = 0; i < palette.length; i += 4) builder.putVec4(palette[i], palette[i + 1], palette[i + 2], palette[i + 3]);
            builder.putVec4(reflected ? 1f : 0f, 0f, 0f, 0f);
        }
    }
}
