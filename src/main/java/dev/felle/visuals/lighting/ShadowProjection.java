package dev.felle.visuals.lighting;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The sun's orthographic view, on a texel grid that stays put on the ground. The grid's phase is carried along from
 * the previous view by how far the camera moved. Snapping to the world origin instead would swing the whole grid by
 * many texels for every tick of sunlight, because its axis turns with the sun and the origin is far away.
 *
 * <p>The grid is also turned about the sunlight. Upright edges all lie along the sun's path, so on an unturned grid
 * the side of a wall or a leg follows one row of texels, which then switches on and off as a whole.
 */
final class ShadowProjection {
    private static final double TURN_COS = Math.cos(Math.toRadians(27)), TURN_SIN = Math.sin(Math.toRadians(27));
    private Vec3 last;
    private double uOffset, vOffset;

    Matrix4f next(Vec3 camera, double angle, int radius, int resolution) {
        double c = Math.cos(angle), s = Math.sin(angle);
        double texel = 2.0 * radius / resolution;
        // World directions of the map's two axes: the sun's sideways axis (c,s,0) and (0,0,-1), turned together.
        double ux = TURN_COS * c, uy = TURN_COS * s, uz = -TURN_SIN;
        double vx = -TURN_SIN * c, vy = -TURN_SIN * s, vz = -TURN_COS;
        if (last != null) {
            double x = camera.x - last.x, y = camera.y - last.y, z = camera.z - last.z;
            uOffset = wrap(uOffset + x * ux + y * uy + z * uz, texel);
            vOffset = wrap(vOffset + x * vx + y * vy + z * vz, texel);
        }
        last = camera;
        // Depth increases toward the sun, matching Minecraft's reversed depth test.
        return new Matrix4f().zero()
            .m00((float)(ux/radius)).m10((float)(uy/radius)).m20((float)(uz/radius)).m30((float)(uOffset/radius))
            .m01((float)(vx/radius)).m11((float)(vy/radius)).m21((float)(vz/radius)).m31((float)(vOffset/radius))
            .m02((float)(-s/(4*radius))).m12((float)(c/(4*radius))).m32(0.5f).m33(1);
    }

    private static double wrap(double value, double texel) {
        return value - Math.rint(value / texel) * texel;
    }
}
