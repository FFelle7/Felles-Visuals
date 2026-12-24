package dev.felle.visuals.nativeshader;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.resources.Identifier;

/**
 * The translucent terrain layer with a sky-lit water surface. Vanilla's "improved transparency" draws that layer in its
 * own multi-stage passes, which never ask for this pipeline, so water simply keeps its usual look there.
 */
public final class NativeWater {
    private static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    private static final RenderPipeline[] variants = new RenderPipeline[2];

    private NativeWater() {}

    static void registerPipelines() {
        if (SODIUM) { NativeSodiumWater.registerPipelines(); return; }
        if (variants[0] != null) return;
        var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/native_water");
        for (int multi = 0; multi < 2; multi++) {
            variants[multi] = RenderPipeline.builder(multi == 1 ? RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET : RenderPipelines.TERRAIN_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/native_water_" + multi))
                .withVertexShader(shader).withFragmentShader(shader).withShaderDefine("ALPHA_CUTOUT", 0.1f)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("NativeShaderData", UniformType.UNIFORM_BUFFER)
                    .withUniform("WaterDepth", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("WaterScene", UniformType.COMBINED_IMAGE_SAMPLER).build()).build();
            RenderPipelines.registerOptional(variants[multi]);
        }
    }

    /** The pipeline for vanilla's translucent layer, or the layer's own one. */
    public static RenderPipeline pipeline(ChunkSectionLayer layer, boolean multi) {
        if (SODIUM || layer != ChunkSectionLayer.TRANSLUCENT || !NativeShaders.wantsWater()) return layer.pipeline(multi);
        registerPipelines();
        return variants[multi ? 1 : 0];
    }
}
