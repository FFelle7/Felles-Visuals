package dev.felle.visuals.pvp;

import net.minecraft.world.phys.Vec3;

/** Reflection line of sight is answered for each entity's own position, never for a neighbour's. */
public final class ReflectionVisibilityTests {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Vec3 camera = new Vec3(0, 70, 0);
        double plane = 64;
        // An obstacle that only stops segments ending past x = 8.45.
        ReflectionVisibility.Ray ray = (from, to) -> to.x > 8.45;

        // Bounds reach x +/- 0.252: the first stays short of the obstacle, the second (same quarter block) does not.
        check(ReflectionVisibility.visible(camera, plane, 8.01, 64, 0.5, 0.6f, 1.8f, ray), "clear player is visible");
        check(!ReflectionVisibility.visible(camera, plane, 8.24, 64, 0.5, 0.6f, 1.8f, ray),
            "a player in the same quarter block but behind the obstacle must not borrow the first answer");

        check(!ReflectionVisibility.visible(camera, plane, 8.24, 64, 0.5, 0.6f, 1.8f, ray), "blocked player is hidden");
        check(ReflectionVisibility.visible(camera, plane, 8.01, 64, 0.5, 0.6f, 1.8f, ray),
            "and the other way round a clear neighbour must not be hidden");

        check(!ReflectionVisibility.visible(camera, 80, 8.01, 64, 0.5, 0.6f, 1.8f, ray), "an entity below the plane");
        System.out.println("ReflectionVisibility: " + checks + " checks passed");
    }
}
