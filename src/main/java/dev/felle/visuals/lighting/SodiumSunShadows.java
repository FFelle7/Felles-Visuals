package dev.felle.visuals.lighting;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.*;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class SodiumSunShadows {
    private static final RenderPipeline[] variants = new RenderPipeline[2];

    private SodiumSunShadows() {}

    static void register() {
        SodiumCasters.register();
        var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/sodium_sun_shadow");
        for (int cutout = 0; cutout < variants.length; cutout++) {
            var layout = BindGroupLayout.builder().withUniform("ShadowData", UniformType.UNIFORM_BUFFER);
            var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sodium_shadow_" + cutout))
                .withBindGroupLayout(ShaderChunkRenderer.BIND_GROUP).withBindGroupLayout(ShaderChunkRenderer.LIGHT_GROUP)
                .withPushConstantSize(20).withShaderDefine("USE_FOG").withShaderDefine("USE_VERTEX_COMPRESSION")
                .withVertexShader(shader).withFragmentShader(shader).withCull(true)
                .withDepthStencilState(DepthStencilState.DEFAULT).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withVertexBinding(0, ChunkMeshFormats.getCurrent().getVertexFormat());
            layout.withUniform("ShadowMap", UniformType.COMBINED_IMAGE_SAMPLER);
            builder.withColorTargetState(ColorTargetState.DEFAULT);
            if (cutout == 1) builder.withShaderDefine("ALPHA_CUTOUT", 0.5f);
            variants[cutout] = builder.withBindGroupLayout(layout.build()).build();
            RenderPipelines.registerOptional(variants[cutout]);
        }
    }

    public static RenderPipeline pipeline(boolean cutout) {
        return variants[cutout ? 1 : 0];
    }

    static void compile() {
        for (var pipeline : variants) RenderSystem.getCompiledPipeline(pipeline);
        SodiumCasters.compile();
    }
}
