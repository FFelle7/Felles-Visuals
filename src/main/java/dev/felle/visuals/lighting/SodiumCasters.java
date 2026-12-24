package dev.felle.visuals.lighting;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import dev.felle.visuals.mixin.sodium.ShadowRegionsAccessor;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Draws contiguous opaque quad ranges directly from Sodium's resident region buffers.
 * Camera visibility and camera-facing face masks are inappropriate for the sun's view. */
final class SodiumCasters {
    private static final RenderPipeline[] pipelines = new RenderPipeline[2];
    private static final List<Group> groups = new ArrayList<>();
    private static DynamicGpuDataStorage<Offset> offsets;
    private static final List<String> noUniforms = List.of();
    private record Group(int layer, GpuBufferSlice origin, List<RenderPass.Draw<Void>> sections) {}
    private record Offset(float x,float y,float z) implements DynamicGpuDataStorage.DynamicGpuData {
        public void write(ByteBuffer b) { b.putFloat(x).putFloat(y).putFloat(z).putFloat(0); }
    }

    static void register() {
        var shader = Identifier.fromNamespaceAndPath("fellesvisuals","core/sodium_sun_depth");
        for (int i=0;i<2;i++) {
            var layout = BindGroupLayout.builder().withUniform("ShadowData",UniformType.UNIFORM_BUFFER)
                    .withUniform("Region",UniformType.UNIFORM_BUFFER);
            var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("fellesvisuals","pipeline/sodium_sun_depth_"+i))
                    .withShaderDefine("USE_VERTEX_COMPRESSION").withVertexShader(shader).withFragmentShader(shader)
                    .withCull(false).withPrimitiveTopology(PrimitiveTopology.QUADS).withDepthStencilState(DepthStencilState.DEFAULT)
                    .withVertexBinding(0,ChunkMeshFormats.getCurrent().getVertexFormat());
            if (i == 1) {
                builder.withShaderDefine("CUTOUT");
                layout.withUniform("Atlas",UniformType.COMBINED_IMAGE_SAMPLER).withUniform("NativeShaderData",UniformType.UNIFORM_BUFFER);
            }
            pipelines[i] = builder.withBindGroupLayout(layout.build()).build();
            RenderPipelines.registerOptional(pipelines[i]);
        }
    }

    static void compile() { for (var pipeline : pipelines) RenderSystem.getCompiledPipeline(pipeline); }

    static void prepare(Vec3 camera, Matrix4f projection, int radius) {
        groups.clear();
        if (offsets == null) offsets = new DynamicGpuDataStorageMapped<>("Shadow regions",16,GpuBuffer.USAGE_UNIFORM,256);
        offsets.endFrame();
        var manager = ((ShadowRegionsAccessor)SodiumWorldRenderer.instance()).fellesvisuals$sections();
        if (manager == null) return;
        var center = new Vector3f();
        int largest = 0;
        for (RenderRegion region : manager.regions.getLoadedRegions()) {
            float x=(float)(region.getOriginX()-camera.x), y=(float)(region.getOriginY()-camera.y), z=(float)(region.getOriginZ()-camera.z);
            if (region.getResources() == null || x > 3*radius || x+128 < -3*radius ||
                    y > 3*radius || y+64 < -3*radius || z > 1.5f*radius || z+128 < -1.5f*radius) continue;
            var vertexBuffer = region.getResources().getGeometryBuffer();
            var origin = offsets.writeData(new Offset(x,y,z));
            for (int layer=0; layer<2; layer++) {
                var storage = region.getStorage(layer == 0 ? DefaultTerrainRenderPasses.SOLID : DefaultTerrainRenderPasses.CUTOUT);
                if (storage == null) continue;
                var draws = new ArrayList<RenderPass.Draw<Void>>();
                for (int i=0; i<RenderRegion.REGION_SIZE; i++) {
                    long ptr = storage.getDataPointer(i);
                    if (SectionRenderDataUnsafe.getSliceMask(ptr) == 0) continue;
                    center.set(x+(i>>5)*16+8, y+(i&3)*16+8, z+((i>>2)&7)*16+8);
                    projection.transformPosition(center);
                    if (Math.abs(center.x)>1+14f/radius || Math.abs(center.y)>1+14f/radius ||
                        Math.abs(center.z-0.5f)>0.5f+3f/radius) continue;
                    int vertices = 0;
                    for (int slice=0; slice<7; slice++) vertices += (int)SectionRenderDataUnsafe.getVertexCount(ptr,slice);
                    int count = vertices / 4 * 6;
                    if (count == 0) continue;
                    largest = Math.max(largest,count);
                    draws.add(new RenderPass.Draw<>(0,vertexBuffer,null,null,0,count,(int)SectionRenderDataUnsafe.getBaseVertex(ptr),null));
                }
                if (!draws.isEmpty()) groups.add(new Group(layer,origin,draws));
            }
        }
        if (largest > 0) RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(largest);
    }

    static void draw(RenderPass pass, GpuSampler sampler, GpuTextureView atlas) {
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        for (var group : groups) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipelines[group.layer]));
            pass.setUniform("Region",group.origin);
            if (group.layer == 1) pass.setUniform("Atlas",atlas,sampler);
            pass.drawMultipleIndexed(group.sections,indices.getBuffer(),indices.type(),noUniforms,null);
        }
    }

    static void reset() {
        groups.clear();
        if (offsets != null) offsets.close();
        offsets = null;
    }
}
