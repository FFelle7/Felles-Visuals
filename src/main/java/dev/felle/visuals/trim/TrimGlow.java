package dev.felle.visuals.trim;

import dev.felle.visuals.SettingsFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.cosmetics.OfflineAvatar;
import dev.felle.visuals.killlab.EntityFx;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import com.mojang.blaze3d.vertex.PoseStack;

/**
 * Armor trims that give off light in their own material's colour: the pattern itself burns, light spreads across the
 * armor around it, and a faint halo stands just off the surface. Works on any trim, resource-pack ones included,
 * because it reads the trim's real texture. Saved to config/fellesvisuals/trimglow.json.
 */
public final class TrimGlow {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(SURFACE_PIPELINE);
        RenderPipelines.registerOptional(HALO_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(SURFACE_OIT);
        dev.felle.visuals.render.OitPipelines.register(HALO_OIT);
    }

    public static final class Config {
        public boolean enabled = true, shimmer = true, onlyMine = false;
        public float strength = 1f, halo = 0.6f;

        void normalize() {
            strength = Float.isFinite(strength) ? Math.clamp(strength, 0.1f, 2f) : 1f;
            halo = Float.isFinite(halo) ? Math.clamp(halo, 0f, 1f) : 0.6f;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Config CONFIG = load();
    private static final int FULL_BRIGHT = 15728880;
    private static final RenderPipeline SURFACE_PIPELINE = pipeline("surface", "TRIM_SURFACE");
    private static final RenderPipeline HALO_PIPELINE = pipeline("halo", "TRIM_HALO");
    private static final net.minecraft.client.renderer.oit.OitPipelineSet SURFACE_OIT = oit("surface", "TRIM_SURFACE", false);
    private static final net.minecraft.client.renderer.oit.OitPipelineSet HALO_OIT = oit("halo", "TRIM_HALO", true);
    private static final Function<Identifier, RenderType> SURFACE = Util.memoize(t -> type("surface", SURFACE_PIPELINE, SURFACE_OIT, t));
    private static final Function<Identifier, RenderType> HALO = Util.memoize(t -> type("halo", HALO_PIPELINE, HALO_OIT, t));

    private TrimGlow() {}

    private static RenderPipeline pipeline(String name, String define) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/trim_glow");
        return RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/trim_glow_" + name))
            .withVertexShader(shader).withFragmentShader(shader)
            .withShaderDefine(define)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withCull(false)
            .build();
    }

    private static net.minecraft.client.renderer.oit.OitPipelineSet oit(String name, String define, boolean additive) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/trim_glow");
        return dev.felle.visuals.render.OitPipelines.build("fellesvisuals_trim_glow_" + name,
            RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
                .withVertexShader(shader).withFragmentShader(shader)
                .withShaderDefine(define)
                .withCull(false), true, additive);
    }

    private static RenderType type(String name, RenderPipeline pipeline, net.minecraft.client.renderer.oit.OitPipelineSet oit, Identifier texture) {
        return RenderType.create("fellesvisuals_trim_glow_" + name,
            RenderSetup.builder(pipeline).withTexture("Sampler0", texture).useLightmap().setOitPipelines(oit).createRenderSetup());
    }

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("trimglow.json"); }

    private static Config load() {
        try {
            if (Files.exists(path())) {
                Config loaded = SettingsFiles.read(path(), text -> GSON.fromJson(text, Config.class));
                if (loaded != null) { loaded.normalize(); return loaded; }
            }
        } catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not read trim glow settings", e); }
        return new Config();
    }

    public static void save() {
        CONFIG.normalize();
        try { Files.createDirectories(path().getParent()); SettingsFiles.write(path(), GSON.toJson(CONFIG)); }
        catch (Exception e) { org.apache.logging.log4j.LogManager.getLogger("FellesVisuals").warn("Could not save trim glow settings", e); }
    }

    /** Adds the light passes for a trim that vanilla has just drawn. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void submit(OrderedSubmitNodeCollector collector, Model model, Object state, PoseStack pose, RenderType trim, UvMapping uv) {
        if (!CONFIG.enabled) return;
        // A body taking a hit or coming apart has its own light; layering more over it would wash that out.
        if (state instanceof LivingEntityRenderState living && EntityFx.active(living)) return;
        if (CONFIG.onlyMine && !(state instanceof AvatarRenderState avatar && OfflineAvatar.isYou(avatar))) return;
        Identifier texture = EntityFx.textureOf(trim);
        if (texture == null) return;
        // Strength in alpha (halved so it can overdrive), halo size in red, shimmer in green.
        int settings = Math.round(CONFIG.strength * 127.5f) << 24 | Math.round(CONFIG.halo * 255f) << 16 | (CONFIG.shimmer ? 255 : 0) << 8;
        collector.submitModel(model, state, pose, SURFACE.apply(texture), FULL_BRIGHT, OverlayTexture.NO_OVERLAY, settings, uv, 0);
        if (CONFIG.halo > 0.01f) collector.submitModel(model, state, pose, HALO.apply(texture), FULL_BRIGHT, OverlayTexture.NO_OVERLAY, settings, uv, 0);
    }
}
