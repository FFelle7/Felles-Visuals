package dev.felle.visuals.killlab;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Hit impacts and the dissolve work on an entity's real models, whatever the mob. Every model an entity submits while
 * an effect runs passes through here: its own body and every layer on it, such as armour, are handled the same way.
 */
public final class EntityFx {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(DISSOLVE_PIPELINE);
        RenderPipelines.registerOptional(DUST_PIPELINE);
        RenderPipelines.registerOptional(IMPACT_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(IMPACT_OIT);
        KillFxRenderer.registerPipelines();
    }

    public static final RenderStateDataKey<PixelDust.Body> DISSOLVE = RenderStateDataKey.create(() -> "fellesvisuals:dissolve");
    public static final RenderStateDataKey<HitImpacts.Hit> IMPACT = RenderStateDataKey.create(() -> "fellesvisuals:impact");
    /** Below this progress the head still has cosmetics and held items attached. */
    private static final float ATTACHMENTS_LEAVE = 0.3f;

    private static final RenderPipeline DISSOLVE_PIPELINE = pipeline("dissolve", "FX_DISSOLVE", DepthStencilState.DEFAULT, ColorTargetState.DEFAULT);
    private static final RenderPipeline DUST_PIPELINE = pipeline("dust", "FX_DUST", DepthStencilState.DEFAULT, ColorTargetState.DEFAULT);
    private static final RenderPipeline IMPACT_PIPELINE = pipeline("impact", "FX_IMPACT", new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false),
        new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA));
    private static final net.minecraft.client.renderer.oit.OitPipelineSet IMPACT_OIT = dev.felle.visuals.render.OitPipelines.build(
        "fellesvisuals_entity_impact",
        RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/entity_fx"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/entity_fx"))
            .withShaderDefine("FX_IMPACT")
            .withCull(false), true, false);
    private static final int MAX_CACHED_TYPES = 256;
    private static final Map<Identifier, RenderType> DISSOLVE_CACHE = lruMap(MAX_CACHED_TYPES);
    private static final Map<Identifier, RenderType> DUST_CACHE = lruMap(MAX_CACHED_TYPES);
    private static final Map<Identifier, RenderType> IMPACT_CACHE = lruMap(MAX_CACHED_TYPES);

    private static final Map<RenderType, Identifier> TEXTURES = new java.util.WeakHashMap<>();

    private static <K, V> Map<K, V> lruMap(int maxEntries) {
        return new java.util.LinkedHashMap<>(32, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > maxEntries;
            }
        };
    }

    private static RenderType dissolveType(Identifier texture) {
        return DISSOLVE_CACHE.computeIfAbsent(texture, t -> type("dissolve", t, DISSOLVE_PIPELINE, true));
    }

    private static RenderType dustType(Identifier texture) {
        return DUST_CACHE.computeIfAbsent(texture, t -> type("dust", t, DUST_PIPELINE, true));
    }

    private static RenderType impactType(Identifier texture) {
        return IMPACT_CACHE.computeIfAbsent(texture, t -> type("impact", t, IMPACT_PIPELINE, true));
    }

    public static void reset() {
        DISSOLVE_CACHE.clear();
        DUST_CACHE.clear();
        IMPACT_CACHE.clear();
        TEXTURES.clear();
    }
    private static final Identifier NO_TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "none");
    private static Field typeState, setupTextures;
    private static Method bindingLocation;

    private EntityFx() {}

    private static RenderPipeline pipeline(String name, String define, DepthStencilState depth, ColorTargetState color) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/entity_fx");
        return RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/entity_" + name))
            .withVertexShader(shader).withFragmentShader(shader)
            .withShaderDefine(define)
            .withDepthStencilState(depth)
            .withColorTargetState(color)
            .withCull(false)
            .build();
    }

    private static RenderType type(String name, Identifier texture, RenderPipeline pipeline, boolean lightmap) {
        var setup = RenderSetup.builder(pipeline).withTexture("Sampler0", texture);
        if (lightmap) setup.useLightmap();
        if (pipeline == IMPACT_PIPELINE) setup.setOitPipelines(IMPACT_OIT);
        return RenderType.create("fellesvisuals_entity_" + name, setup.createRenderSetup());
    }

    /** Whether this state has anything for the collector to do; plain entities skip all of this. */
    public static boolean active(LivingEntityRenderState state) {
        FabricRenderState data = (FabricRenderState) state;
        return data.getData(DISSOLVE) != null || (data.getData(IMPACT) != null && HitImpacts.replacesRedTint());
    }

    /** Submits one model of an entity with whichever effects are running on it. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void model(OrderedSubmitNodeCollector collector, Model model, Object modelState, PoseStack pose, RenderType type, int light, int overlay, int tint,
                      UvMapping uv, int outline, LivingEntityRenderState state, CameraRenderState camera) {
        FabricRenderState data = (FabricRenderState) state;
        PixelDust.Body body = data.getData(DISSOLVE);
        if (body != null) {
            if (dev.felle.visuals.pvp.EntityReflections.rendering()) return;
            Identifier texture = textureOf(type);
            if (texture == null) {
                // An effect layer without a texture of its own, such as an outline: nothing to take apart.
                if (body.seconds() < ATTACHMENTS_LEAVE) collector.submitModel(model, modelState, pose, type, light, overlay, tint, uv, outline);
                return;
            }
            if (camera == null || camera.pos == null) return;
            if (body.capturesThisFrame()) capture(body, model, modelState, pose, texture, camera);
            int front = Math.clamp(Math.round((float) (body.frontY() - camera.pos.y + 512.0) * 32f), 0, 65535);
            collector.submitModel(model, modelState, pose, dissolveType(texture), light, OverlayTexture.pack(front, rgb565(body.hotColor)), tint, uv, outline);
            return;
        }
        collector.submitModel(model, modelState, pose, type, light, overlay, tint, uv, outline);
        HitImpacts.Hit hit = data.getData(IMPACT);
        if (hit == null || !HitImpacts.replacesRedTint() || camera == null || camera.pos == null) return;
        Identifier texture = textureOf(type);
        if (texture == null) return;
        int height = Math.clamp(Math.round((float) (hit.y() - camera.pos.y + 512.0) * 32f), 0, 65535);
        int progress = Math.round(hit.progress() * 4095f);
        int color = Math.round(Math.min(1f, hit.strength() * 0.8f) * 255f) << 24 | hit.color();
        collector.submitModel(model, modelState, pose, impactType(texture), 15728880, OverlayTexture.pack(height, progress), color, uv, 0);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void capture(PixelDust.Body body, Model model, Object modelState, PoseStack pose, Identifier texture, CameraRenderState camera) {
        var gpu = Minecraft.getInstance().getTextureManager().getTexture(texture).getTexture();
        PixelDust.Group group = body.group(texture, dustType(texture));
        model.setupAnim(modelState);
        model.renderToBuffer(pose, new PixelDust.Capture(body, group, camera.pos.x, camera.pos.y, camera.pos.z, gpu.getWidth(0), gpu.getHeight(0)), 15728880, OverlayTexture.NO_OVERLAY, -1);
    }

    private static int rgb565(int rgb) {
        return (rgb >> 19 & 31) << 11 | (rgb >> 10 & 63) << 5 | (rgb >> 3 & 31);
    }

    /** A collector that applies the running effects to everything a render layer submits. */
    public static SubmitNodeCollector forLayers(SubmitNodeCollector real, LivingEntityRenderState state, CameraRenderState camera) {
        return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(), new Class<?>[] {SubmitNodeCollector.class},
            new LayerHandler(real, state, camera));
    }

    private record LayerHandler(OrderedSubmitNodeCollector real, LivingEntityRenderState state, CameraRenderState camera) implements InvocationHandler {
        private static final Class<?>[] MODEL_PARAMETERS = {
            Model.class, Object.class, PoseStack.class, RenderType.class, int.class, int.class, int.class, UvMapping.class, int.class
        };

        @SuppressWarnings("rawtypes")
        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if (name.equals("submitModel") && Arrays.equals(method.getParameterTypes(), MODEL_PARAMETERS)) {
                model(real, (Model) args[0], args[1], (PoseStack) args[2], (RenderType) args[3], (int) args[4], (int) args[5], (int) args[6], (UvMapping) args[7], (int) args[8], state, camera);
                return null;
            }
            PixelDust.Body body = ((FabricRenderState) state).getData(DISSOLVE);
            if (body != null && body.seconds() > ATTACHMENTS_LEAVE && (name.equals("submitCustomGeometry") || name.equals("submitItem"))) return null;
            if (name.equals("order") && args.length == 1) return Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                new Class<?>[] {OrderedSubmitNodeCollector.class}, new LayerHandler(((SubmitNodeCollector) real).order((int) args[0]), state, camera));
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            return method.invoke(real, args);
        }
    }

    /** The texture a render type draws with, or null if it has none. */
    public static Identifier textureOf(RenderType type) {
        Identifier known = TEXTURES.computeIfAbsent(type, EntityFx::lookupTexture);
        return known == NO_TEXTURE ? null : known;
    }

    private static Identifier lookupTexture(RenderType type) {
        try {
            if (typeState == null) {
                typeState = RenderType.class.getDeclaredField("state");
                typeState.setAccessible(true);
                setupTextures = RenderSetup.class.getDeclaredField("textures");
                setupTextures.setAccessible(true);
            }
            Object binding = ((Map<?, ?>) setupTextures.get(typeState.get(type))).get("Sampler0");
            if (binding == null) return NO_TEXTURE;
            if (bindingLocation == null) {
                bindingLocation = binding.getClass().getDeclaredMethod("location");
                bindingLocation.setAccessible(true);
            }
            return (Identifier) bindingLocation.invoke(binding);
        } catch (ReflectiveOperationException | RuntimeException error) {
            org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not read a render type's texture", error);
            return NO_TEXTURE;
        }
    }
}
