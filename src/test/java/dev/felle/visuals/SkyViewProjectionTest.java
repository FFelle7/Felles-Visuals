package dev.felle.visuals;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.felle.visuals.sky.SkyViewProjection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Executable regression checks for a stable sky with real camera rotation and FOV. */
public final class SkyViewProjectionTest {
    private static final float EPSILON = 0.00002f;

    public static void main(String[] args) {
        perspectiveRaysMatchCameraOrientation();
        walkingBobDoesNotMoveSky();
        cameraTurnsStillMoveSky();
        fieldOfViewAndAspectStillWork();
        System.out.println("SkyViewProjection tests passed");
    }

    private static void perspectiveRaysMatchCameraOrientation() {
        for (float fov : new float[] {45f, 70f, 110f}) {
            for (float aspect : new float[] {1f, 16f / 9f, 21f / 9f}) {
                for (float yaw : new float[] {-135f, 0f, 80f}) {
                    for (float pitch : new float[] {-65f, 0f, 55f}) {
                        for (boolean zeroToOne : new boolean[] {false, true}) {
                            var camera = camera(fov, aspect, yaw, pitch, zeroToOne);
                            var projectionBefore = new Matrix4f(camera.projectionMatrix);
                            var rotationBefore = new Matrix4f(camera.viewRotationMatrix);
                            var inverse = SkyViewProjection.inverse(camera);
                            require(new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix)
                                .mul(inverse).equals(new Matrix4f(), 0.0001f), "View/projection inverse is incorrect");
                            float halfHeight = (float) Math.tan(Math.toRadians(fov) * 0.5);
                            for (float x : new float[] {-1f, 0f, 1f}) {
                                for (float y : new float[] {-1f, 0f, 1f}) {
                                    var expected = new Vector3f(x * halfHeight * aspect, y * halfHeight, -1f)
                                        .normalize().rotate(camera.orientation);
                                    near(ray(inverse, x, y), expected, "Ray does not match camera orientation");
                                }
                            }
                            require(camera.projectionMatrix.equals(projectionBefore), "Projection input was mutated");
                            require(camera.viewRotationMatrix.equals(rotationBefore), "Rotation input was mutated");
                        }
                    }
                }
            }
        }
    }

    /**
     * Mirrors 26.3 GameRenderer.renderLevel/bobView: CameraRenderState is extracted first, then P * bob
     * is built in a different matrix. Inverting the latter was the regression: it animated sky rays
     * with every step. Exercise real bob amplitudes and phases, while preserving the clean camera.
     */
    private static void walkingBobDoesNotMoveSky() {
        var camera = camera(75f, 16f / 9f, 42f, -18f, false);
        camera.entityRenderState.isPlayer = true;
        var projectionBefore = new Matrix4f(camera.projectionMatrix);
        var rotationBefore = new Matrix4f(camera.viewRotationMatrix);
        var stationarySky = SkyViewProjection.inverse(camera);
        boolean bobActuallyMovedWorld = false;
        for (float amount : new float[] {0f, 0.05f, 0.15f}) {
            for (int frame = 0; frame < 24; frame++) {
                float walkDistance = frame / 12f;
                camera.entityRenderState.bob = amount;
                camera.entityRenderState.backwardsInterpolatedWalkDistance = walkDistance;
                var bobStack = new PoseStack();
                bobStack.translate(Mth.sin(walkDistance * (float) Math.PI) * amount * 0.5f,
                    -Math.abs(Mth.cos(walkDistance * (float) Math.PI) * amount), 0f);
                bobStack.rotateDegrees(Axis.ZP, Mth.sin(walkDistance * (float) Math.PI) * amount * 3f);
                bobStack.rotateDegrees(Axis.XP,
                    Math.abs(Mth.cos(walkDistance * (float) Math.PI - 0.2f) * amount) * 5f);
                // This is the actual final world projection captured by the old ModifyArg hook.
                var levelProjection = new Matrix4f(camera.projectionMatrix).mul(bobStack.last().pose());
                var oldBobbedInverse = new Matrix4f(levelProjection).mul(camera.viewRotationMatrix).invert();
                var sky = SkyViewProjection.inverse(camera);
                for (float x : new float[] {-0.8f, 0f, 0.8f}) {
                    for (float y : new float[] {-0.6f, 0f, 0.6f}) {
                        near(ray(sky, x, y), ray(stationarySky, x, y), "Walking bob moved the sky");
                        if (ray(oldBobbedInverse, x, y).distance(ray(stationarySky, x, y)) > 0.001f)
                            bobActuallyMovedWorld = true;
                    }
                }
            }
        }
        require(bobActuallyMovedWorld, "Bob fixture failed to reproduce the old sky movement");
        require(camera.projectionMatrix.equals(projectionBefore), "Walking bob changed extracted projection");
        require(camera.viewRotationMatrix.equals(rotationBefore), "Walking bob changed real camera orientation");
    }

    private static void cameraTurnsStillMoveSky() {
        var forward = camera(70f, 16f / 9f, 0f, 0f, false);
        near(ray(SkyViewProjection.inverse(forward), 0f, 0f), new Vector3f(0f, 0f, -1f), "Forward ray changed");
        var turned = camera(70f, 16f / 9f, 90f, -30f, false);
        var expected = new Vector3f(0f, 0f, -1f).rotate(turned.orientation);
        near(ray(SkyViewProjection.inverse(turned), 0f, 0f), expected, "Real camera turn was suppressed");
        require(ray(SkyViewProjection.inverse(forward), 0f, 0f)
            .distance(ray(SkyViewProjection.inverse(turned), 0f, 0f)) > 1f, "Camera rotation had no effect");
    }

    private static void fieldOfViewAndAspectStillWork() {
        var narrow = SkyViewProjection.inverse(camera(45f, 16f / 9f, 0f, 0f, false));
        var wide = SkyViewProjection.inverse(camera(100f, 16f / 9f, 0f, 0f, false));
        near(ray(narrow, 0f, 0f), ray(wide, 0f, 0f), "FOV moved the center ray");
        require(ray(wide, 1f, 0f).x > ray(narrow, 1f, 0f).x + 0.2f, "FOV does not widen the sky view");
        var square = SkyViewProjection.inverse(camera(70f, 1f, 0f, 0f, false));
        var ultrawide = SkyViewProjection.inverse(camera(70f, 21f / 9f, 0f, 0f, false));
        near(ray(square, 0f, 1f), ray(ultrawide, 0f, 1f), "Aspect changed vertical FOV");
        require(ray(ultrawide, 1f, 0f).x > ray(square, 1f, 0f).x, "Aspect does not widen horizontal FOV");
    }

    private static CameraRenderState camera(float fov, float aspect, float yaw, float pitch, boolean zeroToOne) {
        var camera = new CameraRenderState();
        camera.orientation.set(new Quaternionf().rotateY((float) Math.toRadians(yaw))
            .rotateX((float) Math.toRadians(pitch)));
        camera.viewRotationMatrix.rotation(camera.orientation.conjugate(new Quaternionf()));
        camera.projectionMatrix.perspective((float) Math.toRadians(fov), aspect, 0.05f, 512f, zeroToOne);
        return camera;
    }

    private static Vector3f ray(Matrix4f inverse, float x, float y) {
        var world = inverse.transform(new Vector4f(x, y, 1f, 1f));
        return new Vector3f(world.x / world.w, world.y / world.w, world.z / world.w).normalize();
    }

    private static void near(Vector3f actual, Vector3f expected, String message) {
        require(actual.distance(expected) < EPSILON, message + ": " + actual + " versus " + expected);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
