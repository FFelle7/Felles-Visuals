package dev.felle.visuals.weather;

import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.resources.Identifier;

/** Weather-only low-alpha pipelines: the particle shader's 0.1 cutoff erases fine rain streaks. */
public final class PremiumWeatherPipelines {
    public static void registerPipelines() {
        RenderPipelines.registerOptional(WEATHER);
        RenderPipelines.registerOptional(OIT_WEATHER.depthBoundsPipeline());
        RenderPipelines.registerOptional(OIT_WEATHER.transmittancePipeline());
        RenderPipelines.registerOptional(OIT_WEATHER.accumulatePipeline());
    }

    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("fellesvisuals", "core/premium_precipitation");
    private static final RenderPipeline WEATHER = RenderPipeline.builder(RenderPipelines.WEATHER_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/weather"))
        .withFragmentShader(SHADER)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .build();
    private static final OitPipelineSet OIT_WEATHER = OitPipelineSet.builder("fellesvisuals_weather",
        RenderPipeline.builder(RenderPipelines.OIT_PARTICLE_SNIPPET).withFragmentShader(SHADER).withCull(false))
        .build();

    private PremiumWeatherPipelines() {}

    public static RenderPipeline replace(RenderPipeline vanilla) {
        if (vanilla == RenderPipelines.WEATHER) return WEATHER;
        if (vanilla == RenderPipelines.OIT_WEATHER.depthBoundsPipeline()) return OIT_WEATHER.depthBoundsPipeline();
        if (vanilla == RenderPipelines.OIT_WEATHER.transmittancePipeline()) return OIT_WEATHER.transmittancePipeline();
        if (vanilla == RenderPipelines.OIT_WEATHER.accumulatePipeline()) return OIT_WEATHER.accumulatePipeline();
        return vanilla;
    }
}
