package dev.felle.visuals.lighting;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.*;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class SodiumSunShadows {
    private static final java.lang.invoke.MethodHandle SPHERICAL = resolveFog();
    private static final RenderPipeline[] variants = new RenderPipeline[SPHERICAL == null ? 2 : 4];

    private static java.lang.invoke.MethodHandle resolveFog() {
        try {
            Class<?> type = Class.forName(ShaderChunkRenderer.class.getName() + "$ShaderCompilationParameters",
                    false, ShaderChunkRenderer.class.getClassLoader());
            var signature = java.lang.invoke.MethodType.methodType(boolean.class);
            return java.lang.invoke.MethodHandles.publicLookup().findVirtual(type, "useSphericalFog", signature)
                    .asType(signature.appendParameterTypes(Object.class));
        } catch (ClassNotFoundException legacy) {
            return null;
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException("Unsupported Sodium fog parameters", changed);
        }
    }

    public static RenderPipeline pipeline(boolean cutout, Object parameters) {
        try {
            boolean spherical = (boolean) SPHERICAL.invokeExact(parameters);
            return variants[(spherical ? 2 : 0) + (cutout ? 1 : 0)];
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot read Sodium fog settings", failure);
        }
    }

    private SodiumSunShadows() {}

    /** Newer Sodium moves terrain by a camera offset and chooses the fog shape per draw. */
    public static boolean modernFog() { return SPHERICAL != null; }

    public static boolean sphericalFog(Object parameters) {
        if (SPHERICAL == null || parameters == null) return false;
        try { return (boolean) SPHERICAL.invokeExact(parameters); }
        catch (Throwable unknown) {
            if (unknown instanceof VirtualMachineError fatal) throw fatal;
            return false;
        }
    }

    static void register() {
        SodiumCasters.register();
        var shader = Identifier.fromNamespaceAndPath("fellesvisuals", "core/sodium_sun_shadow");
        for (int cutout = 0; cutout < variants.length; cutout++) {
            var layout = BindGroupLayout.builder().withUniform("ShadowData", UniformType.UNIFORM_BUFFER)
                .withUniform("NativeShaderData", UniformType.UNIFORM_BUFFER);
            var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("fellesvisuals", "pipeline/sodium_shadow_" + cutout))
                .withBindGroupLayout(ShaderChunkRenderer.BIND_GROUP).withBindGroupLayout(ShaderChunkRenderer.LIGHT_GROUP)
                .withPushConstantSize(20).withShaderDefine("USE_FOG").withShaderDefine("USE_VERTEX_COMPRESSION")
                .withVertexShader(shader).withFragmentShader(shader).withCull(true)
                .withDepthStencilState(DepthStencilState.DEFAULT).withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withVertexBinding(0, ChunkMeshFormats.getCurrent().getVertexFormat());
            layout.withUniform("ShadowMap", UniformType.COMBINED_IMAGE_SAMPLER);
            builder.withColorTargetState(ColorTargetState.DEFAULT);
            if (SPHERICAL != null) builder.withShaderDefine("FELLES_CAMERA_OFFSET");
            if (cutout >= 2) builder.withShaderDefine("USE_SPHERICAL_FOG");
            if ((cutout & 1) != 0) builder.withShaderDefine("ALPHA_CUTOUT", 0.5f);
            variants[cutout] = builder.withBindGroupLayout(layout.build()).build();
            RenderPipelines.registerOptional(variants[cutout]);
        }
    }

    public static RenderPipeline pipeline(boolean cutout) {
        return variants[cutout ? 1 : 0];
    }

    static boolean registered() {
        return variants[0] != null;
    }

    static void compile() {
        if (!registered()) register();
        for (var pipeline : variants) RenderSystem.getCompiledPipeline(pipeline);
        SodiumCasters.compile();
    }
}
