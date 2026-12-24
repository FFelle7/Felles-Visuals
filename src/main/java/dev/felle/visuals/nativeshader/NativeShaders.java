package dev.felle.visuals.nativeshader;

import static dev.felle.visuals.nativeshader.NativeShaderFrame.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.felle.visuals.EffectGuard;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.SettingsFiles;
import dev.felle.visuals.lighting.DynamicLights;
import dev.felle.visuals.lighting.ShadowQuality;
import dev.felle.visuals.lighting.SunShadows;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * FClient Shaders: decides each frame which parts of the native look run and fills the one parameter block they share.
 * Nothing here knows about OpenGL or Vulkan, and nothing allocates once a frame.
 */
public final class NativeShaders {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-shaders.json");
    private static final long SAVE_DELAY = 750_000_000L;
    public static final NativeShaderProfile PROFILE = load();

    private static final ShaderPackGuard IRIS = ShaderPackGuard.forIris(FabricLoader.getInstance().isModLoaded("iris"));
    private static final LightingCurve CURVE = new LightingCurve();
    private static final CoolLights COOL = new CoolLights();
    private static final NativeShaderFrame FRAME_DATA = new NativeShaderFrame();
    // The storage skips a write that equals the previous one, and an object always equals itself. Two take turns.
    private static final Upload FIRST = new Upload(), SECOND = new Upload();
    private static final Matrix4f viewProjection = new Matrix4f(), inverse = new Matrix4f();
    private static final Vector4f sunClip = new Vector4f();
    private static final Vector3f skyTint = new Vector3f(), blockTint = new Vector3f();
    private static final float[] handColor = {1, 1, 1}, scratch = {1, 1, 1};

    private static DynamicGpuDataStorage<Upload> uniforms;
    private static GpuBufferSlice buffer;
    private static boolean flip, active, uploadFailed;
    private static BooleanSupplier paused = () -> false;
    private static long saveAt, lastFrame;
    private static float exposureToSky = 1f, skyTarget = 1f, handLevel, handTarget;
    private static TextureAtlas waterAtlas;
    private static TextureAtlasSprite waterStill, waterFlow;
    // Everything that moves in the wind, in the order the shader tells them apart: leaves, single plants, then the lower
    // and upper halves of tall ones. Wood, crops on stems and anything attached to a wall stay still.
    private static final String[][] SWAYING = {
        {"oak_leaves", "spruce_leaves", "birch_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "cherry_leaves",
            "azalea_leaves", "flowering_azalea_leaves", "pale_oak_leaves", "orange_poplar_leaves", "red_poplar_leaves", "yellow_poplar_leaves"},
        {"short_grass", "fern", "bush", "short_dry_grass", "poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy", "allium", "wheat_stage7", "sweet_berry_bush_stage3"},
        {"tall_grass_bottom", "large_fern_bottom", "rose_bush_bottom"}, {"tall_grass_top", "large_fern_top", "rose_bush_top"}};
    private static final float[] swayRects = new float[4 * SWAY_COUNT], swayEnds = new float[4];

    private NativeShaders() {}

    // ------------------------------------------------------------------ settings

    private static NativeShaderProfile load() {
        try {
            var saved = SettingsFiles.read(FILE, text -> GSON.fromJson(text, NativeShaderProfile.class));
            if (saved != null) return saved.normalize();
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not load the shader settings", error);
        }
        return new NativeShaderProfile();
    }

    /** Values apply at once; the file is written after the last change of a drag. */
    public static void changed() {
        PROFILE.normalize();
        saveAt = System.nanoTime() + SAVE_DELAY;
        if (saveAt == 0) saveAt = 1;
    }

    public static void flush() {
        if (saveAt == 0) return;
        saveAt = 0;
        try { SettingsFiles.write(FILE, GSON.toJson(PROFILE)); }
        catch (Exception error) { org.slf4j.LoggerFactory.getLogger("FellesVisuals").warn("Could not save the shader settings", error); }
    }

    /** Fullbright replaces world lighting, so it can hold the module back without changing its settings. */
    public static void pauseWhile(BooleanSupplier condition) { paused = condition; }

    // ------------------------------------------------------------------ who owns what

    /** One decision per tick, so a frame can never be drawn half native and half vanilla. */
    public static boolean active() { return active; }

    public static boolean wantsShadows() { return active && PROFILE.shadows; }

    /** Better Shadows keeps its own quality while it is switched on by itself. */
    public static ShadowQuality shadowQuality(ShadowQuality own) { return wantsShadows() ? PROFILE.shadowQuality : own; }

    /** The water shader reads the world behind it, so it only runs in a pass that offers that. */
    static boolean wantsWater() { return wantsWaterScene() && NativeWaterScene.bound(); }

    static boolean wantsWaterScene() { return active && PROFILE.water && buffer != null && waterStill != null; }

    /** Leaves only move inside the shader that also receives sunlight, so that one is kept on under a grey sky as well. */
    public static boolean wantsWind() { return active && PROFILE.wind(); }

    public static String status() {
        if (!PROFILE.enabled()) return "Vanilla lighting";
        if (IRIS.unknown()) return "Paused · cannot read the Iris shader pack state";
        if (IRIS.yielding()) return "Paused · an Iris shader pack is active";
        if (EffectGuard.NATIVE_SHADERS.isPaused()) return "Paused after an error · press F3 + T to retry";
        if (paused.getAsBoolean()) return "Paused while Fullbright is on";
        return PROFILE.adjusted() ? PROFILE.preset.label + " · adjusted" : PROFILE.preset.label;
    }

    // ------------------------------------------------------------------ lifecycle

    public static void registerPipelines() {
        if (PROFILE.enabled() || Boolean.getBoolean("fellesvisuals.eagerPipelines")) {
            NativePost.registerPipelines();
            NativeWater.registerPipelines();
        }
    }

    public static void tick(Minecraft client) {
        if (saveAt != 0 && System.nanoTime() - saveAt >= 0) flush();
        boolean yielding = IRIS.update();
        boolean before = active;
        active = client.level != null && PROFILE.enabled() && !yielding && !paused.getAsBoolean() && !EffectGuard.NATIVE_SHADERS.isPaused();
        if (!active) {
            if (before) releaseWorld();
            return;
        }
        var camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;
        var position = camera.blockPosition();
        skyTarget = client.level.getBrightness(LightLayer.SKY, position) / 15f;
        if (PROFILE.coolLights) COOL.tick(client.level, position);
        else COOL.clear();
        handTarget = 0f;
        if (PROFILE.handLight && client.player != null) {
            var stack = client.player.getMainHandItem();
            int light = DynamicLights.itemLight(stack), other = DynamicLights.itemLight(client.player.getOffhandItem());
            if (other > light) { stack = client.player.getOffhandItem(); light = other; }
            if (light > 0) {
                handTarget = light / 15f;
                unpack(DynamicLights.itemColor(stack), handColor);
            }
        }
    }

    private static void releaseWorld() {
        NativePost.reset();
        NativeWaterScene.reset();
        COOL.clear();
        handLevel = handTarget = 0f;
        lastFrame = 0;
    }

    /** Resource reload, level change or disconnect. */
    public static void reset() {
        releaseWorld();
        waterAtlas = null;
        waterStill = waterFlow = null;
        java.util.Arrays.fill(swayEnds, 0f);
        buffer = null;
        uploadFailed = false;
        if (uniforms != null) { uniforms.close(); uniforms = null; }
    }

    static void fail(RuntimeException error) {
        active = false;
        EffectGuard.NATIVE_SHADERS.pause(error, () -> { NativePost.reset(); NativeWaterScene.reset(); });
    }

    // ------------------------------------------------------------------ each frame

    /** Runs before the first world draw. Better Shadows' shaders read the block too, so it is neutral when only they run. */
    public static void prepare(LevelRenderState state) {
        if (!active && !FellesVisualsClient.settings().betterShadows) { buffer = null; return; }
        if (active) {
            try { fill(state); }
            catch (RuntimeException error) { fail(error); }
        }
        if (!active || !FRAME_DATA.finite()) FRAME_DATA.neutral();
        if (uploadFailed) return;
        try {
            if (uniforms == null) uniforms = new DynamicGpuDataStorageMapped<>("FClient Shaders", BYTES, GpuBuffer.USAGE_UNIFORM, 2);
            uniforms.endFrame();
            buffer = uniforms.writeData((flip = !flip) ? FIRST : SECOND);
        } catch (RuntimeException error) {
            buffer = null;
            uploadFailed = true;
            fail(error);
        }
    }

    /** Null only when the GPU refused the block. Better Shadows then stays off as well. */
    public static GpuBufferSlice buffer() { return buffer; }

    public static void bind(RenderPass pass) {
        if (buffer != null) pass.setUniform("NativeShaderData", buffer);
    }

    /** After the world, before the hand and HUD. */
    public static void renderPost() {
        if (!active || buffer == null || !PROFILE.post()) { NativePost.reset(); return; }
        try { NativePost.render(buffer, FRAME_DATA, PROFILE.shafts()); }
        catch (RuntimeException error) { fail(error); }
    }

    private static void fill(LevelRenderState state) {
        var camera = state.cameraRenderState;
        var sky = state.skyRenderState;
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var out = FRAME_DATA;
        out.neutral();
        long now = System.nanoTime();
        float seconds = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        exposureToSky += (skyTarget - exposureToSky) * Math.min(1f, seconds * 2f);
        handLevel += (handTarget - handLevel) * Math.min(1f, seconds * 9f);

        boolean overworld = sky.skybox == DimensionType.Skybox.OVERWORLD;
        boolean vivid = PROFILE.vivid(), dive = camera.fogType == FogType.WATER;
        boolean clearAir = camera.fogType == FogType.NONE || camera.fogType == FogType.ATMOSPHERIC;
        float rain = overworld ? 1f - Math.clamp(sky.rainBrightness, 0f, 1f) : 0f;
        float height = (float) Math.cos(sky.sunAngle);
        float light = 0f;
        if (overworld) {
            CURVE.update(height, -(float) Math.sin(sky.sunAngle), rain, PROFILE.lighting ? PROFILE.warmth * (vivid ? 1.3f : 1f) : 0f,
                PROFILE.lighting ? PROFILE.coolShade * (vivid ? 1.5f : 1f) : 0f, vivid ? 0.74f : LightingCurve.SHADOW_CONTRAST);
            boolean sun = height > 0f;
            float angle = sun ? sky.sunAngle : sky.moonAngle;
            float up = (float) Math.cos(angle);
            light = NativeShaderMath.ramp(up, 0.008f, 0.228f) * (1f - rain) * (sun ? 1f : 0.25f);
            // The same axis the shadow map looks along.
            out.put(SUN_DIR, -(float) Math.sin(angle), up, 0f, light);
            out.put(KEY, CURVE.key, 0.7f);
            out.put(FILL, CURVE.fill, vivid ? 0.4f * CURVE.day * (1f - rain) * exposureToSky : 0f);
            out.put(SHADOW, CURVE.shadow, PROFILE.leaves() ? vivid ? 1.7f : 1f : 0f);
        }
        out.values[KEY + 3] = PROFILE.deepContact ? 0.82f : 0.7f;

        PremiumSkyRenderer.arenaProjection(viewProjection, camera.projectionMatrix);
        float scale = Math.abs(viewProjection.m11()) * target.height * 0.5f;
        viewProjection.mul(camera.viewRotationMatrix);
        out.forward(viewProjection);
        inverse.set(viewProjection).invert();
        out.inverse(inverse);
        out.put(FRAME, target.width, target.height, (float) (now % 64_000_000_000L / 1e9), RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1f : 0f);

        var fog = camera.fogData.color;
        float hr = square(fog.x), hg = square(fog.y), hb = square(fog.z), blocks = Math.max(32f, camera.fogData.renderDistanceEnd);
        out.put(HORIZON, hr, hg, hb, blocks);
        var above = sky.skyColor;
        out.put(ZENITH, overworld ? square(above.x()) : hr, overworld ? square(above.y()) : hg, overworld ? square(above.z()) : hb, exposureToSky);

        if (PROFILE.atmosphere && overworld && clearAir)
            out.put(HAZE, PROFILE.haze * exposureToSky, blocks * 0.28f, blocks, 0.8f * CURVE.golden * (1f - rain));
        if (PROFILE.contactShade) out.put(OCCLUSION, PROFILE.contactStrength, PROFILE.deepContact ? 1.9f : 1.25f, scale,
            (PROFILE.fineContact ? 12f : 6f) * (PROFILE.deepContact ? 1.5f : 1f));
        if (handLevel > 0.01f && clearAir) {
            float gain = (vivid ? 3f : 2.4f) * handLevel;
            scratch[0] = handColor[0]; scratch[1] = handColor[1]; scratch[2] = handColor[2];
            out.put(HAND, scratch[0] * gain, scratch[1] * gain, scratch[2] * gain, 4f + 9f * handLevel);
        }
        if (PROFILE.toneMapping) out.put(TONE, PROFILE.exposure, 0.60f, PROFILE.white(), 1f);
        else out.put(TONE, PROFILE.exposure, 1f, 1f, 0f);

        sunClip.set(out.values[SUN_DIR], out.values[SUN_DIR + 1], out.values[SUN_DIR + 2], 0f).mul(viewProjection);
        boolean ahead = sunClip.w > 0.05f;
        float rays = 0f;
        if (PROFILE.rays() && overworld && clearAir) {
            // Air lit along the whole view is seen in every direction; rays drawn from the sun's image need it on screen.
            if (PROFILE.shafts() && SunShadows.casting()) rays = (0.24f + 0.04f * CURVE.golden) * light * (0.4f + 0.6f * CURVE.day) * exposureToSky;
            else if (ahead) rays = 0.13f * light * exposureToSky;
        }
        if (dive) {
            // Ambience draws an underwater world of its own. Two of them would only be murky.
            var own = FellesVisualsClient.settings();
            boolean clear = PROFILE.water && !(own.ambience && own.ambienceUnderwater);
            out.put(DIVE, 1f, clear ? Math.min(blocks, 40f) : 1e6f, 0f, 0f);
            if (clear && overworld && PROFILE.atmosphere) rays = 0.24f * light * exposureToSky;
        }
        out.put(GLOW, PROFILE.bloom, 0.62f, rays, PROFILE.wide() ? 0.8f * PROFILE.bloom : 0f);
        boolean open = vivid && overworld && clearAir;
        out.put(GRADE, open ? 0.75f * (1f - CURVE.day) * exposureToSky : 0f, PROFILE.film() ? 0.4f : 0f, vivid ? 0.94f : 1f,
            open ? 0.9f * CURVE.golden * (1f - rain) : 0f);
        out.put(SUN_SCREEN, ahead ? sunClip.x / sunClip.w * 0.5f + 0.5f : 0f, ahead ? sunClip.y / sunClip.w * 0.5f + 0.5f : 0f, ahead ? NativeShaderMath.ramp(sunClip.w, 0.05f, 0.4f) : 0f,
            target.width / (float) Math.max(1, target.height));

        var eye = camera.pos;
        int cool = COOL.count;
        out.put(CAMERA, wrap(eye.x), wrap(eye.y), wrap(eye.z), cool);
        for (int i = 0; i < cool; i++) {
            out.put(COOL_LIGHTS + 4 * i, (float) (COOL.x[i] - eye.x), (float) (COOL.y[i] - eye.y), (float) (COOL.z[i] - eye.z), COOL.reach[i]);
            unpack(COOL.color[i], scratch);
            NativeShaderMath.equalLuma(scratch);
            // Daylight drowns a soul torch out.
            out.put(COOL_COLORS + 4 * i, scratch, (vivid ? 0.8f : 0.55f) * COOL.weight[i] * (1f - 0.85f * (overworld ? CURVE.day * exposureToSky : 0f)));
        }
        if (PROFILE.water) {
            findSprites();
            if (waterStill != null) {
                boolean mirror = overworld && clearAir;
                out.put(WATER, 0.6f, mirror ? PROFILE.reflection : 0f, mirror ? 0.9f * PROFILE.reflection : 0f, 0.26f);
                out.put(LAGOON, 0.30f, PROFILE.foam ? 0.65f : 0f, PROFILE.mirror() && !dive ? 1f : 0f, 1f);
                rectangle(out, WATER_STILL, waterStill);
                rectangle(out, WATER_FLOW, waterFlow);
            }
        }
        if (PROFILE.wind()) {
            findSprites();
            float wind = 1f + 0.7f * rain;
            out.put(SWAY, 0.035f * wind, 0.075f * wind, 0f, 0f);
            out.put(SWAY_KINDS, swayEnds[0], swayEnds[1], swayEnds[2], swayEnds[3]);
            System.arraycopy(swayRects, 0, out.values, SWAY_RECTS, swayRects.length);
        }
    }

    private static void findSprites() {
        var atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        if (atlas == waterAtlas) return;
        waterAtlas = atlas;
        waterStill = atlas.getSprite(Identifier.withDefaultNamespace("block/water_still"));
        waterFlow = atlas.getSprite(Identifier.withDefaultNamespace("block/water_flow"));
        int found = 0;
        for (int kind = 0; kind < SWAYING.length; kind++) {
            for (String name : SWAYING[kind]) {
                var id = Identifier.withDefaultNamespace("block/" + name);
                var sprite = atlas.getSprite(id);
                // A resource pack or another version may not have it.
                if (found == SWAY_COUNT || !sprite.contents().name().equals(id)) continue;
                rectangle(swayRects, 4 * found++, sprite);
            }
            swayEnds[kind] = found;
        }
    }

    private static void rectangle(NativeShaderFrame out, int at, TextureAtlasSprite sprite) { rectangle(out.values, at, sprite); }

    /**
     * Half a texel larger than the sprite. Mesh coordinates are rounded and pulled inwards or outwards by a hair, and a
     * vertex or edge pixel that misses its own rectangle would show the block grid. Sprites keep more than that apart.
     */
    private static void rectangle(float[] out, int at, TextureAtlasSprite sprite) {
        float u = 0.5f * (sprite.getU1() - sprite.getU0()) / Math.max(1, sprite.contents().width());
        float v = 0.5f * (sprite.getV1() - sprite.getV0()) / Math.max(1, sprite.contents().height());
        out[at] = sprite.getU0() - u; out[at + 1] = sprite.getV0() - v;
        out[at + 2] = sprite.getU1() + u; out[at + 3] = sprite.getV1() + v;
    }

    private static float square(float value) { return value * value; }
    private static float wrap(double value) { return (float) (value - Math.floor(value / 256.0) * 256.0); }

    static void unpack(int rgb, float[] into) {
        into[0] = (rgb >> 16 & 255) / 255f; into[1] = (rgb >> 8 & 255) / 255f; into[2] = (rgb & 255) / 255f;
    }

    // ------------------------------------------------------------------ light map

    /**
     * Colours the 16 by 16 light map, which every block, entity and particle already reads on both backends. The vectors
     * in the state may be shared constants, so they are replaced and never written to.
     */
    public static void light(LightmapRenderState state) {
        if (!active) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        // The curve belongs to the sky; without one its last colours must not linger.
        if (PROFILE.lighting && level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD) {
            skyTint.set(state.skyLightColor).mul(CURVE.key[0], CURVE.key[1], CURVE.key[2]);
            state.skyLightColor = skyTint;
        }
        if (PROFILE.blockLight) {
            LightingCurve.warmLamps(PROFILE.warmth * (PROFILE.vivid() ? 1.3f : 1f), scratch);
            blockTint.set(state.blockLightTint).mul(scratch[0], scratch[1], scratch[2]);
            state.blockLightTint = blockTint;
        }
    }

    private static final class Upload implements DynamicGpuDataStorage.DynamicGpuData {
        @Override public void write(ByteBuffer bytes) { FRAME_DATA.write(bytes); }
    }
}
