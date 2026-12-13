package dev.felle.visuals.pvp;

import net.minecraft.world.phys.Vec3;

/** Line of sight from the camera, via the reflecting plane, to an entity's bounds. */
final class ReflectionVisibility {
    /** Whether block collision stops the segment. */
    interface Ray {
        boolean blocked(Vec3 from, Vec3 to);
    }

    private ReflectionVisibility() {}

    /**
     * Conservative all-corners check. Every entity is traced at its own position: a nearby entity can sit on the other
     * side of an edge, so one answer is never reused for another.
     */
    static boolean visible(Vec3 camera, double plane, double x, double y, double z, float width, float height, Ray ray) {
        double ey = y + Math.max(.05, height * .5);
        double mirrorY = 2 * plane - camera.y;
        double denom = ey - mirrorY;
        if (denom <= 0) return false;
        double t = (plane - mirrorY) / denom;
        if (t <= 0 || t >= 1) return false;
        Vec3 contact = new Vec3(camera.x + (x - camera.x) * t, plane + .02, camera.z + (z - camera.z) * t);
        if (ray.blocked(camera, contact)) return false;
        double radius = Math.max(.05, width * .42);
        for (int corner = 0; corner < 8; corner++) {
            double dx = (corner & 1) == 0 ? -radius : radius;
            double dz = (corner & 2) == 0 ? -radius : radius;
            double dy = (corner & 4) == 0 ? .05 : Math.max(.08, height * .9);
            if (ray.blocked(contact, new Vec3(x + dx, y + dy, z + dz))) return false;
        }
        return true;
    }
}
