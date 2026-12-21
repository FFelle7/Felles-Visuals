package dev.felle.visuals.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.function.Consumer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;

/** Shared helper so every translucent custom RenderType supports MC 26.3 Improved Transparency (OIT). */
public final class OitPipelines {
    private OitPipelines() {}

    public static OitPipelineSet build(String name, RenderPipeline.Builder base, boolean depthTest, boolean additive) {
        if (additive) base.withShaderDefine("OIT_ADDITIVE");
        OitPipelineSet.Builder builder = OitPipelineSet.builder(name, base);
        if (!depthTest) builder.withoutDepthTest();
        return builder.build();
    }

    public static OitPipelineSet build(String name, RenderPipeline.Builder base, boolean depthTest,
                                       boolean additive, Consumer<RenderPipeline.Builder> customizer) {
        if (additive) base.withShaderDefine("OIT_ADDITIVE");
        customizer.accept(base);
        OitPipelineSet.Builder builder = OitPipelineSet.builder(name, base);
        if (!depthTest) builder.withoutDepthTest();
        return builder.build();
    }

    public static void register(OitPipelineSet set) {
        RenderPipelines.registerOptional(set.depthBoundsPipeline());
        RenderPipelines.registerOptional(set.transmittancePipeline());
        RenderPipelines.registerOptional(set.accumulatePipeline());
    }
}
