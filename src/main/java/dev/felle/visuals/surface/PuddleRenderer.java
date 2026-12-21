package dev.felle.visuals.surface;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import dev.felle.visuals.world.WorldMesh;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/** Translucent shallow-water film. The terrain remains visible beneath view-dependent sky reflections. */
final class PuddleRenderer {
    static void registerPipelines() {
        RenderPipelines.registerOptional(PIPELINE);
        RenderPipelines.registerOptional(ENTITY_PIPELINE);
        dev.felle.visuals.render.OitPipelines.register(OIT);
        dev.felle.visuals.render.OitPipelines.register(ENTITY_OIT);
    }

    private static final RenderPipeline PIPELINE = pipeline(false), ENTITY_PIPELINE = pipeline(true);
    private static final net.minecraft.client.renderer.oit.OitPipelineSet OIT = oit(false), ENTITY_OIT = oit(true);
    private static final RenderType MATERIAL = material(false);
    private static final RenderType ENTITY_MATERIAL = material(true);
    private final WorldMesh mesh, entityMesh;
    private boolean failed;

    PuddleRenderer(int capacity) { mesh = new WorldMesh(capacity, false); entityMesh = new WorldMesh(capacity, false); }
    void clear() { mesh.clear(); entityMesh.clear(); }
    boolean hasGeometry() { return !failed && (mesh.vertices() > 0 || entityMesh.vertices() > 0); }
    int quadCount() { return (mesh.vertices() + entityMesh.vertices()) / 4; }

    private static RenderPipeline pipeline(boolean entities) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/weather_puddle");
        var builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", entities ? "pipeline/weather_puddle_entities" : "pipeline/weather_puddle"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withCull(false);
        var group = BindGroupLayout.builder().withUniform("SkyEnvironment", UniformType.COMBINED_IMAGE_SAMPLER);
        if (entities) { builder.withShaderDefine("ENTITY_REFLECTION"); group.withUniform("EntityEnvironment", UniformType.COMBINED_IMAGE_SAMPLER); }
        return builder.withBindGroupLayout(group.build()).build();
    }

    private static net.minecraft.client.renderer.oit.OitPipelineSet oit(boolean entities) {
        Identifier shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/weather_puddle");
        var builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                .withVertexShader(shader).withFragmentShader(shader)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false);
        var group = BindGroupLayout.builder().withUniform("SkyEnvironment", UniformType.COMBINED_IMAGE_SAMPLER);
        if (entities) { builder.withShaderDefine("ENTITY_REFLECTION"); group.withUniform("EntityEnvironment", UniformType.COMBINED_IMAGE_SAMPLER); }
        builder.withBindGroupLayout(group.build());
        return dev.felle.visuals.render.OitPipelines.build(entities ? "fellesvisuals_entity_puddle" : "fellesvisuals_weather_puddle",
                builder, true, false);
    }

    private static RenderType material(boolean entities) {
        var setup = RenderSetup.builder(entities ? ENTITY_PIPELINE : PIPELINE)
                .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                .setOitPipelines(entities ? ENTITY_OIT : OIT);
        setup.withTexture("SkyEnvironment", PremiumSkyRenderer.ARENA_SKY_TEXTURE,
                () -> RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.LINEAR, FilterMode.LINEAR, false));
        if (entities) setup.withTexture("EntityEnvironment", dev.felle.visuals.pvp.EntityReflections.TEXTURE,
                () -> RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        return RenderType.create(entities ? "fellesvisuals_entity_puddle" : "fellesvisuals_weather_puddle", setup.createRenderSetup());
    }

    /** Edge values fade unsupported boundaries rather than drawing any water past the supporting block. */
    void cell(int x, float height, int z, double camX, double camY, double camZ, float light, float wet,
              float rain, SkySettings settings, float nw, float sw, float se, float ne) {
        WorldMesh target = Math.abs(height + .005 - dev.felle.visuals.pvp.EntityReflections.plane()) < .01 ? entityMesh : mesh;
        if (target.full()) return;
        float ax = (float) (x - camX), bx = ax + 1, az = (float) (z - camZ), bz = az + 1;
        float y = (float) (height + 0.005 - camY);
        // Bounded, periodic texture coordinates retain fine wave detail far from world origin.
        float u = Math.floorMod(x, 4096), v = Math.floorMod(z, 4096);
        int lightReflection = quantize(light) | quantize(settings.puddleReflection) << 4;
        int roughRipple = quantize(settings.puddleRoughness) | quantize(rain * settings.puddleRipples / 1.5f) << 4;
        int wetCoverage = quantize(wet) | quantize(settings.puddleCoverage) << 4;
        int base = lightReflection << 16 | roughRipple << 8 | wetCoverage;
        target.vertex(ax, y, az, u, v, alpha(base, nw));
        target.vertex(ax, y, bz, u, v + 1, alpha(base, sw));
        target.vertex(bx, y, bz, u + 1, v + 1, alpha(base, se));
        target.vertex(bx, y, az, u + 1, v, alpha(base, ne));
    }

    void submit(LevelRenderContext context) {
        if (!hasGeometry()) return;
        try {
            RenderSystem.getCompiledPipeline(PIPELINE);
            PremiumSkyRenderer.prepareArenaEnvironment();
            if(mesh.vertices()>0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), MATERIAL, mesh);
            if(entityMesh.vertices()>0) context.submitNodeCollector().submitCustomGeometry(context.poseStack(), ENTITY_MATERIAL, entityMesh);
        } catch (RuntimeException error) {
            failed = true;
            java.util.logging.Logger.getLogger("FellesVisuals").log(java.util.logging.Level.WARNING,
                    "Puddle reflections unavailable; wet ground remains active. Reload resources to retry.", error);
        }
    }

    private static int quantize(float value) { return Math.round(Math.clamp(value, 0, 1) * 15); }
    private static int alpha(int rgb, float a) { return Math.round(Math.clamp(a, 0, 1) * 255) << 24 | rgb; }
}
