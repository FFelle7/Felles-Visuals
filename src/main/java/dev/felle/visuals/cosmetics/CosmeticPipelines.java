package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.felle.visuals.render.OitPipelines;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * Two render types carry every cosmetic: opaque, procedurally shaded surfaces (lit by the world, with
 * emissive detail computed per pixel) and light (sparkles, flames, bolts, orbits and bloom).
 */
public final class CosmeticPipelines {
    private static final Identifier SELECTED_SETS = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/cosmetics/selected_sets.png");
    private static final RenderPipeline SURFACE_PIPELINE = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/cosmetic_surface"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_surface"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_surface"))
        .withCull(false)
        .withColorTargetState(ColorTargetState.DEFAULT)
        .build();
    static final RenderType SURFACE = RenderType.create("fellesvisuals_cosmetic_surface",
        RenderSetup.builder(SURFACE_PIPELINE).withTexture("Sampler0", SELECTED_SETS).useLightmap().createRenderSetup());
    private static final Identifier SKY_ATLAS = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/cosmetics/sky_collection.png");
    private static final RenderPipeline CELESTIAL_PIPELINE = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sky_collection"))
        .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_surface"))
        .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/sky_collection"))
        .withCull(false)
        .withColorTargetState(ColorTargetState.DEFAULT)
        .build();
    static final RenderType CELESTIAL = RenderType.create("fellesvisuals_sky_collection",
        RenderSetup.builder(CELESTIAL_PIPELINE).withTexture("Sampler0", SKY_ATLAS).useLightmap().createRenderSetup());
    private static final Identifier RELICS_ATLAS = Identifier.fromNamespaceAndPath("fellesvisuals", "textures/cosmetics/relics.png");
    static final RenderType RELICS = RenderType.create("fellesvisuals_relics",
        RenderSetup.builder(CELESTIAL_PIPELINE).withTexture("Sampler0", RELICS_ATLAS).useLightmap().createRenderSetup());
    private static final RenderPipeline FX_PIPELINE = effectsPipeline("cosmetic_fx", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final OitPipelineSet FX_OIT = effectsOit("cosmetic_fx", Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"), true);
    private static final RenderPipeline AURA_ACCENTS_PIPELINE = effectsPipeline("aura_accents", CompareOp.ALWAYS_PASS);
    private static final OitPipelineSet AURA_ACCENTS_OIT = effectsOit("aura_accents", Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"), false);
    static final RenderType AURA_ACCENTS = RenderType.create("fellesvisuals_aura_accents", RenderSetup.builder(AURA_ACCENTS_PIPELINE).setOitPipelines(AURA_ACCENTS_OIT).createRenderSetup());
    /** Other players' aura accents: hidden behind walls like the rest of them, so an aura is never a wallhack. */
    private static final RenderPipeline AURA_ACCENTS_OCCLUDED_PIPELINE = effectsPipeline("aura_accents_occluded", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final OitPipelineSet AURA_ACCENTS_OCCLUDED_OIT = effectsOit("aura_accents_occluded", Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"), true);
    static final RenderType AURA_ACCENTS_OCCLUDED = RenderType.create("fellesvisuals_aura_accents_occluded", RenderSetup.builder(AURA_ACCENTS_OCCLUDED_PIPELINE).setOitPipelines(AURA_ACCENTS_OCCLUDED_OIT).createRenderSetup());

    private static OitPipelineSet effectsOit(String name, Identifier frag, boolean depthTest) {
        return OitPipelines.build("fellesvisuals_" + name, RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"))
            .withFragmentShader(frag)
            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), depthTest, false);
    }

    private static OitPipelineSet auraOit(String name, boolean depthTest) {
        return OitPipelines.build("fellesvisuals_" + name, RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/aura"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/aura"))
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false), depthTest, false);
    }

    private static RenderPipeline effectsPipeline(String name, CompareOp depth) {
        return RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/cosmetic_fx"))
            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(depth, false))
            // Premultiplied: rgb adds light, alpha veils what is behind (smoke in flames, the halo of a bolt),
            // so effects keep their shape and colour against a bright sky instead of clipping to white.
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withCull(false)
            .build();
    }
    static final RenderType FX = RenderType.create("fellesvisuals_cosmetic_fx", RenderSetup.builder(FX_PIPELINE).setOitPipelines(FX_OIT).createRenderSetup());
    /** Your own aura shows through walls; other players' auras are depth tested, so walls hide them. */
    private static final RenderPipeline AURA_PIPELINE = auraPipeline("aura", CompareOp.ALWAYS_PASS);
    private static final OitPipelineSet AURA_OIT = auraOit("aura", false);
    private static final RenderPipeline AURA_OCCLUDED_PIPELINE = auraPipeline("aura_occluded", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final OitPipelineSet AURA_OCCLUDED_OIT = auraOit("aura_occluded", true);

    private static RenderPipeline auraPipeline(String name, CompareOp depth) {
        return RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/aura"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("fellesvisuals", "core/aura"))
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.ENTITY)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withDepthStencilState(new DepthStencilState(depth, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
            .withCull(false)
            .build();
    }
    static final RenderType AURA = RenderType.create("fellesvisuals_aura", RenderSetup.builder(AURA_PIPELINE).withTexture("Sampler0", AuraPoseTexture.ID).setOitPipelines(AURA_OIT).createRenderSetup());
    static final RenderType AURA_OCCLUDED = RenderType.create("fellesvisuals_aura_occluded", RenderSetup.builder(AURA_OCCLUDED_PIPELINE).withTexture("Sampler0", AuraPoseTexture.ID).setOitPipelines(AURA_OCCLUDED_OIT).createRenderSetup());

    public static void registerPipelines() {
        RenderPipelines.registerOptional(SURFACE_PIPELINE);
        RenderPipelines.registerOptional(CELESTIAL_PIPELINE);
        RenderPipelines.registerOptional(FX_PIPELINE);
        RenderPipelines.registerOptional(AURA_ACCENTS_PIPELINE);
        RenderPipelines.registerOptional(AURA_PIPELINE);
        RenderPipelines.registerOptional(AURA_OCCLUDED_PIPELINE);
        RenderPipelines.registerOptional(AURA_ACCENTS_OCCLUDED_PIPELINE);
        OitPipelines.register(FX_OIT);
        OitPipelines.register(AURA_ACCENTS_OIT);
        OitPipelines.register(AURA_ACCENTS_OCCLUDED_OIT);
        OitPipelines.register(AURA_OIT);
        OitPipelines.register(AURA_OCCLUDED_OIT);
    }

    public static void prepareAssets(net.minecraft.client.Minecraft client) {
        client.getTextureManager().getTexture(SELECTED_SETS);
        AuraPoseTexture.prepare();
        // Cape tiles load lazily on first Cape Library / worn-cape access to avoid decoding 59 capes at startup.
    }

    private CosmeticPipelines() {}
}
