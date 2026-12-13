package dev.felle.visuals.pvp;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.sky.PremiumSkyRenderer;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Isolated reflected real entity renders, projected only onto the selected exposed horizontal plane. */
public final class EntityReflections {
    public static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("fellesvisuals", "dynamic/arena_entities");
    public static boolean debugDisable;
    private static Surface surface;
    private static RenderBuffers buffers;
    private static FeatureRenderDispatcher dispatcher;
    private static ProjectionMatrixBuffer projection;
    private static boolean failed;
    private static double plane = Double.NaN;
    private static boolean rendering;
    private static boolean drawing;
    private static final SubmitNodeStorage STORAGE = new SubmitNodeStorage();
    private static final PoseStack POSE = new PoseStack();
    private static final Matrix4f REFLECTED_PROJECTION = new Matrix4f();
    /** True while entities are being submitted for the mirrored view. */
    public static boolean rendering() { return rendering; }
    /** True while the mirrored frame is prepared and drawn by its own dispatcher. */
    public static boolean drawing() { return drawing; }
    private EntityReflections() {}
    private static boolean reflectGround() {
        var s = FellesVisualsClient.settings();
        return s.ironArena && s.arenaReflectEntities && s.arenaReflectionStrength > 0f && s.arenaStyle != ArenaStyle.OPEN_SKY;
    }
    public static double plane() { return plane; }
    /** Release render resources and allow retry after resource reload. */
    public static void reset() {
        plane = Double.NaN; failed = false;
        if (surface != null) { Minecraft.getInstance().getTextureManager().release(TEXTURE); surface = null; }
        if (dispatcher != null) { dispatcher.close(); dispatcher = null; }
        if (buffers != null) { buffers.close(); buffers = null; }
        if (projection != null) { projection.close(); projection = null; }
    }
    public static void render(LevelRenderState state) {
        Minecraft mc = Minecraft.getInstance();
        var target = mc.gameRenderer.mainRenderTarget();
        if (target.width < 1 || target.height < 1) return;
        plane = Double.NaN;
        if (failed || debugDisable) return;
        if ((!(reflectGround()) && !dev.felle.visuals.surface.SurfaceMemory.hasReflectivePuddles()) || mc.level == null || mc.player == null || state.cameraRenderState.pos == null) {
            if (surface != null) reset();
            return;
        }
        try {
            Vec3 camera = state.cameraRenderState.pos;
            plane = reflectGround() ? IronArena.reflectionPlane(camera.x, camera.y, camera.z) : Double.NaN;
            if (!Double.isFinite(plane)) plane = dev.felle.visuals.surface.SurfaceMemory.reflectionPlane(camera.x, camera.y, camera.z);
            Matrix4f proj = PremiumSkyRenderer.arenaProjectionCopy();
            if (!Double.isFinite(plane) || proj == null) { plane = Double.NaN; return; }
            prepare(target.width, target.height);
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            encoder.clearColorAndDepthTextures(surface.getTexture(), new Vector4f(0,0,0,0), surface.depth, 0.0);
            if (buffers == null) {
                buffers = new RenderBuffers(1);
                dispatcher = new FeatureRenderDispatcher(buffers, mc.getModelManager(), mc.getAtlasManager(), mc.font, mc.gameRenderer.gameRenderState());
                projection = new ProjectionMatrixBuffer("FellesVisuals reflected entities");
            }
            STORAGE.getSubmitsPerOrder().clear();
            STORAGE.setUseImprovedTransparency(false);
            POSE.pushPose();
            POSE.setIdentity();
            POSE.translate(0, 2 * (plane - camera.y), 0);
            POSE.scale(1, -1, 1);
            boolean hasSelf = false;
            int count = 0;
            for (EntityRenderState entity : state.entityRenderStates) {
                if (count++ >= 64) break;
                if (entity instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar && avatar.id == mc.player.getId()) hasSelf = true;
                // Keep both render cost and conservative visibility raycasts bounded.
                submit(mc, state, STORAGE, POSE, camera, entity);
            }
            if (!hasSelf) submit(mc, state, STORAGE, POSE, camera, mc.getEntityRenderDispatcher().extractEntity(mc.player, state.worldPartialTicks));
            POSE.popPose();
            var originalProjection = RenderSystem.getProjectionMatrixBuffer();
            var originalProjectionType = RenderSystem.getProjectionType();
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try {
                // Extra horizontal flip offsets mirrored winding; the arena shader flips texture X back.
                Matrix4f reflectedProjection = REFLECTED_PROJECTION.scaling(-1, 1, 1).mul(proj);
                RenderSystem.setProjectionMatrix(projection.getBuffer(reflectedProjection), ProjectionType.PERSPECTIVE);

                drawing = true;
                try (var frame = dispatcher.prepareFrame(STORAGE);
                     var pass = encoder.createRenderPass(() -> "FellesVisuals reflected entities", surface.getTextureView(), Optional.empty(), surface.depthView, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                } finally {
                    drawing = false;
                }
            } finally {
                STORAGE.getSubmitsPerOrder().clear();
                stack.popMatrix();
                if (originalProjection != null) RenderSystem.setProjectionMatrix(originalProjection, originalProjectionType);
                buffers.endFrame();
            }
        } catch (RuntimeException e) {
            failed = true; plane = Double.NaN;
            org.slf4j.LoggerFactory.getLogger("FellesVisuals").error("Entity reflection disabled after rendering failure", e);
        }
    }
    private static void submit(Minecraft mc, LevelRenderState state, SubmitNodeStorage storage, PoseStack pose, Vec3 camera, EntityRenderState entity) {
        if (entity == null || entity.isInvisible || entity.y < plane-.05 || entity.y-plane > 24 || entity.distanceToCameraSq > 4096 || !visible(mc, camera, entity)) return;
        rendering = true;
        try { mc.getEntityRenderDispatcher().submit(entity, state.cameraRenderState, entity.x-camera.x, entity.y-camera.y, entity.z-camera.z, pose, storage); }
        finally { rendering = false; }
    }
    private static boolean visible(Minecraft mc, Vec3 camera, EntityRenderState e) {
        return ReflectionVisibility.visible(camera, plane, e.x, e.y, e.z, e.boundingBoxWidth, e.boundingBoxHeight,
                (from, to) -> mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                        mc.player)).getType() != HitResult.Type.MISS);
    }
    private static void prepare(int w,int h) {
        if(surface!=null && surface.width==w && surface.height==h) return;
        var fresh=new Surface(w,h);
        Minecraft.getInstance().getTextureManager().register(TEXTURE,fresh);
        surface=fresh;
    }
    private static final class Surface extends AbstractTexture {
        final int width,height; GpuTexture depth; GpuTextureView depthView;
        Surface(int w,int h) {
            width=w;height=h;var d=RenderSystem.getDevice();
            texture=d.createTexture("FellesVisuals reflection entities",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST,GpuFormat.RGBA8_UNORM,w,h,1,1);
            textureView=d.createTextureView(texture); sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            depth=d.createTexture("FellesVisuals reflection depth",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_DST,GpuFormat.D32_FLOAT,w,h,1,1);
            depthView=d.createTextureView(depth);
        }
        @Override public void close(){if(depthView!=null) depthView.close();if(depth!=null)depth.close();if(textureView!=null)textureView.close();if(texture!=null)texture.close();}
    }
}

