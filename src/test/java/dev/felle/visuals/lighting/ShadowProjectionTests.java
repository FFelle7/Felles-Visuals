package dev.felle.visuals.lighting;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Shadow texels must stay put on the ground, both while the sun moves and while the camera moves. */
public final class ShadowProjectionTests {
    private static final int RADIUS = 40, RESOLUTION = 2048;
    private static final double TICK = 2 * Math.PI / 24000;

    public static void main(String[] args) {
        for (double x : new double[] {0, 200, -3000, 250000}) {
            sunMovementDoesNotReshuffleTexels(new Vec3(x, 70, 2 * x));
            cameraMovementKeepsTexelsOnTheGround(new Vec3(x, 70, 2 * x));
        }
        System.out.println("Shadow projection tests passed");
    }

    private static void sunMovementDoesNotReshuffleTexels(Vec3 camera) {
        var projection = new ShadowProjection();
        var point = camera.add(3, -2, 4);
        double[] previous = null;
        for (int tick = 0; tick < 400; tick++) {
            double[] now = texel(projection, camera, point, 0.6 + tick * TICK);
            // Five blocks from the camera the sun moves a shadow by about 0.0013 blocks a tick: a thirtieth of a texel.
            if (previous != null) for (int i = 0; i < 2; i++) require(Math.abs(now[i] - previous[i]) < 0.06,
                    "Texel grid jumped " + (now[i] - previous[i]) + " texels in one tick at x=" + camera.x);
            previous = now;
        }
    }

    private static void cameraMovementKeepsTexelsOnTheGround(Vec3 start) {
        var projection = new ShadowProjection();
        double[] first = null;
        for (int step = 0; step < 400; step++) {
            var camera = start.add(step * 0.037, step * 0.011, -step * 0.023);
            double[] now = texel(projection, camera, start, 0.6);
            if (first == null) first = now;
            for (int i = 0; i < 2; i++) {
                double drift = now[i] - first[i];
                require(Math.abs(drift - Math.rint(drift)) < 0.02, "Texel phase drifted by " + drift + " while walking");
            }
        }
    }

    private static double[] texel(ShadowProjection projection, Vec3 camera, Vec3 point, double angle) {
        var matrix = projection.next(camera, angle, RADIUS, RESOLUTION);
        var p = matrix.transformPosition(new Vector3f((float)(point.x-camera.x), (float)(point.y-camera.y), (float)(point.z-camera.z)));
        return new double[] {p.x * RESOLUTION / 2.0, p.y * RESOLUTION / 2.0};
    }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
