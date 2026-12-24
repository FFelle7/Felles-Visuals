package dev.felle.visuals.nativeshader;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.felle.visuals.lighting.SodiumSunShadows;
import java.util.Optional;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** Sodium's translucent pass with the same water. Loaded only when Sodium is present. */
public final class NativeSodiumWater {
    private static final RenderPipeline[] variants = new RenderPipeline[SodiumSunShadows.modernFog() ? 2 : 1];

    private NativeSodiumWater() {}

    static void registerPipelines() {
        if (variants[0] != null) return;
        var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/sodium_native_water");
        for (int spherical = 0; spherical < variants.length; spherical++) {
            var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sodium_native_water_" + spherical))
                .withBindGroupLayout(ShaderChunkRenderer.BIND_GROUP).withBindGroupLayout(ShaderChunkRenderer.LIGHT_GROUP)
                .withPushConstantSize(3 * Float.BYTES + 2 * Integer.BYTES).withShaderDefine("USE_FOG").withShaderDefine("USE_VERTEX_COMPRESSION")
                .withShaderDefine("ALPHA_CUTOUT", 0.01f).withVertexShader(shader).withFragmentShader(shader).withCull(true)
                .withDepthStencilState(DepthStencilState.DEFAULT).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withVertexBinding(0, ChunkMeshFormats.getCurrent().getVertexFormat())
                .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL));
            if (variants.length > 1) builder.withShaderDefine("FELLES_CAMERA_OFFSET");
            if (spherical == 1) builder.withShaderDefine("USE_SPHERICAL_FOG");
            variants[spherical] = builder.withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("NativeShaderData", UniformType.UNIFORM_BUFFER)
                    .withUniform("WaterDepth", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("WaterScene", UniformType.COMBINED_IMAGE_SAMPLER).build()).build();
            RenderPipelines.registerOptional(variants[spherical]);
        }
    }

    /** Null leaves Sodium's own pipeline in place. */
    public static RenderPipeline pipeline(boolean spherical) {
        if (!NativeShaders.wantsWater()) return null;
        registerPipelines();
        return variants[spherical && variants.length > 1 ? 1 : 0];
    }
}
