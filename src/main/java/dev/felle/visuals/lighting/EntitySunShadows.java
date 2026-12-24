package dev.felle.visuals.lighting;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.*;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** Submit nearby living models from the sun's view, including the first-person player. */
public final class EntitySunShadows {
    private static boolean rendering;
    /** True while the sun shadow map's own non-nested FeatureRenderDispatcher is preparing/executing. */
    public static boolean rendering() { return rendering; }
    private static RenderBuffers buffers;
    private static FeatureRenderDispatcher dispatcher;
    private static ProjectionMatrixBuffer projection;
    private static GpuTexture color;
    private static GpuTextureView colorView;
    private static final SubmitNodeStorage STORAGE = new SubmitNodeStorage();
    private static final PoseStack POSE = new PoseStack();
    private static final Matrix4f CLIP_MATRIX = new Matrix4f();
    private static final IntOpenHashSet SUBMITTED_AVATAR_IDS = new IntOpenHashSet(64);
    private static final ArrayList<AvatarRenderState> VIEW_AVATARS = new ArrayList<>(64);
    private static int lastReused;
    private static final ArrayList<LivingEntity> ENTITY_SCRATCH = new ArrayList<>(64);
    private static final EntityTypeTest<net.minecraft.world.entity.Entity, LivingEntity> LIVING_TEST =
            EntityTypeTest.forClass(LivingEntity.class);

    /**
     * Keeps this frame's player states. The level renderer empties its own list as soon as the main view has submitted
     * it, which is before the sun-shadow pass runs.
     */
    public static void keepViewStates(LevelRenderState state) {
        VIEW_AVATARS.clear();
        if (!dev.felle.visuals.FellesVisualsClient.settings().betterShadows && !dev.felle.visuals.nativeshader.NativeShaders.wantsShadows()) return;
        for (EntityRenderState entity : state.entityRenderStates) {
            if (entity instanceof AvatarRenderState avatar) VIEW_AVATARS.add(avatar);
        }
    }

    /** Player states the last shadow draw reused, for verification. */
    public static int lastReusedStates() { return lastReused; }

    static void draw(LevelRenderState state, Matrix4f matrix, ShadowQuality quality, GpuTextureView depth) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        var camera = state.cameraRenderState.pos;
        int radius = Math.min(32, quality.radius);
        double radiusSq = (double) radius * radius;
        ENTITY_SCRATCH.clear();
        mc.level.getEntities(LIVING_TEST, AABB.ofSize(camera, radius * 2, radius * 2, radius * 2),
                e -> !e.isInvisible() && e.distanceToSqr(camera) <= radiusSq, ENTITY_SCRATCH);
        if (ENTITY_SCRATCH.isEmpty()) return;
        var entities = ENTITY_SCRATCH;
        if (buffers == null) {
            buffers = new RenderBuffers(1);
            dispatcher = new FeatureRenderDispatcher(buffers, mc.getModelManager(), mc.getAtlasManager(), mc.font, mc.gameRenderer.gameRenderState());
            projection = new ProjectionMatrixBuffer("Sunlight entity projection");
            var device = RenderSystem.getDevice();
            color = device.createTexture("Sunlight entity color attachment", GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, quality.resolution, quality.resolution, 1, 1);
            colorView = device.createTextureView(color);
        }
        STORAGE.getSubmitsPerOrder().clear();
        STORAGE.setUseImprovedTransparency(false);
        var entityRenderer = mc.getEntityRenderDispatcher();
        var stack = RenderSystem.getModelViewStack();
        var previous = RenderSystem.getProjectionMatrixBuffer();
        var previousType = RenderSystem.getProjectionType();
        stack.pushMatrix();
        try {
            stack.identity();
            var clipMatrix = matrix;
            if (!RenderSystem.getDevice().getDeviceInfo().isZZeroToOne()) {
                clipMatrix = CLIP_MATRIX.identity().translation(0, 0, -1).scale(1, 1, 2).mul(matrix);
            }
            RenderSystem.setProjectionMatrix(projection.getBuffer(clipMatrix), ProjectionType.ORTHOGRAPHIC);
            SUBMITTED_AVATAR_IDS.clear();
            // Players the main view already prepared are submitted again from that state instead of re-extracting
            // them. Only players: their state carries the entity id, so none can be drawn twice.
            boolean fresh = Boolean.getBoolean("fellesvisuals.sunShadows.freshStates");
            for (AvatarRenderState avatar : VIEW_AVATARS) {
                if (fresh || avatar.isInvisible || avatar.distanceToCameraSq > radiusSq) continue;
                SUBMITTED_AVATAR_IDS.add(avatar.id);
                submitShadowState(entityRenderer, state, camera, avatar);
            }
            lastReused = SUBMITTED_AVATAR_IDS.size();
            for (var entity : entities) {
                if (SUBMITTED_AVATAR_IDS.contains(entity.getId())) continue;
                var extracted = entityRenderer.extractEntity(entity, state.worldPartialTicks);
                if (!(extracted instanceof LivingEntityRenderState living)) continue;
                living.nameTag = null;
                living.shadowPieces.clear();
                living.shadowRadius = 0f;
                living.outlineColor = 0;
                entityRenderer.submit(living, state.cameraRenderState, living.x - camera.x, living.y - camera.y, living.z - camera.z, POSE, STORAGE);
            }
            rendering = true;
            try (var frame = dispatcher.prepareFrame(STORAGE);
                 var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                         () -> "Sunlight entity casters", colorView, Optional.empty(), depth, OptionalDouble.empty())) {
                RenderSystem.bindDefaultUniforms(pass);
                frame.executeSolid(pass);
                // Player skins (and slimes, among others) are translucent models; without this only worn items cast.
                frame.executeTranslucent(pass);
            } finally {
                rendering = false;
            }
        } finally {
            ENTITY_SCRATCH.clear();
            STORAGE.getSubmitsPerOrder().clear();
            stack.popMatrix();
            if (previous != null) RenderSystem.setProjectionMatrix(previous, previousType);
            buffers.endFrame();
        }
    }

    private static void submitShadowState(
            net.minecraft.client.renderer.entity.EntityRenderDispatcher entityRenderer,
            LevelRenderState state,
            net.minecraft.world.phys.Vec3 camera,
            LivingEntityRenderState living) {
        var savedName = living.nameTag;
        float savedShadow = living.shadowRadius;
        int savedOutline = living.outlineColor;
        living.nameTag = null;
        living.shadowRadius = 0f;
        // This pass never draws the outline phase, but preparing it would still build every glowing model again.
        living.outlineColor = 0;
        try {
            entityRenderer.submit(living, state.cameraRenderState, living.x - camera.x, living.y - camera.y, living.z - camera.z, POSE, STORAGE);
        } finally {
            living.nameTag = savedName;
            living.shadowRadius = savedShadow;
            living.outlineColor = savedOutline;
        }
    }

    static void reset() {
        VIEW_AVATARS.clear();
        if (dispatcher != null) dispatcher.close();
        if (buffers != null) buffers.close();
        if (projection != null) projection.close();
        if (colorView != null) colorView.close();
        if (color != null) color.close();
        dispatcher = null;
        buffers = null;
        projection = null;
        colorView = null;
        color = null;
    }
}
