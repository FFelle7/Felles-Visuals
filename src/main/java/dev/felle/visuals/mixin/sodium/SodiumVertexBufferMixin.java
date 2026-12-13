package dev.felle.visuals.mixin.sodium;

import dev.felle.visuals.lighting.ColorLightTint;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Coloured lights: every terrain quad is tinted by the coloured block light in front of it before it is written. */
@Mixin(value = ChunkMeshBufferBuilder.class, remap = false)
abstract class SodiumVertexBufferMixin {
    @Unique private static final ThreadLocal<Object[]> SCRATCH = ThreadLocal.withInitial(() -> new Object[] {
            new float[4], new float[4], new float[4], new int[4], new int[4]});

    @Inject(method = "push([Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexEncoder$Vertex;I)V", at = @At("HEAD"))
    private void fellesvisuals$tint(ChunkVertexEncoder.Vertex[] vertices, int material, CallbackInfo ci) {
        tint(vertices);
    }

    @Inject(method = "writeExternal", at = @At("HEAD"))
    private void fellesvisuals$tintExternal(java.nio.ByteBuffer buffer, int index, ChunkVertexEncoder.Vertex[] vertices, Material material, CallbackInfo ci) {
        tint(vertices);
    }

    @Unique
    private static void tint(ChunkVertexEncoder.Vertex[] vertices) {
        // This hook runs for every terrain quad, even when coloured lighting is disabled.
        if (!dev.felle.visuals.FellesVisualsClient.settings().coloredLights || vertices.length != 4) return;
        Object[] s = SCRATCH.get();
        float[] xs = (float[]) s[0], ys = (float[]) s[1], zs = (float[]) s[2];
        int[] colors = (int[]) s[3], lights = (int[]) s[4];
        for (int i = 0; i < 4; i++) {
            xs[i] = vertices[i].x; ys[i] = vertices[i].y; zs[i] = vertices[i].z;
            colors[i] = vertices[i].color; lights[i] = vertices[i].light;
        }
        ColorLightTint.tintQuad(xs, ys, zs, colors, lights);
        for (int i = 0; i < 4; i++) vertices[i].color = colors[i];
    }
}
