package dev.felle.visuals.music.render;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** An immutable world transform; camera movement changes only the relative translation sent to the GPU. */
public final class LyricsWorldAnchor {
    private final double x, y, z;
    private final Quaternionf orientation;

    public LyricsWorldAnchor(double cameraX, double cameraY, double cameraZ, Quaternionfc cameraOrientation,
                             float localX, float localY, float localZ) {
        orientation = new Quaternionf(cameraOrientation).normalize();
        Vector3f offset = orientation.transform(new Vector3f(localX, localY, localZ));
        x = cameraX + offset.x;
        y = cameraY + offset.y;
        z = cameraZ + offset.z;
    }

    private LyricsWorldAnchor(double worldX, double worldY, double worldZ, Quaternionfc worldOrientation) {
        x = worldX;
        y = worldY;
        z = worldZ;
        orientation = new Quaternionf(worldOrientation).normalize();
    }

    /** Face the captured viewer from an off-axis position, then apply a small roll in the text plane. */
    public static LyricsWorldAnchor facingViewer(double cameraX, double cameraY, double cameraZ, Quaternionfc cameraOrientation,
                                                 float localX, float localY, float localZ, float rollRadians) {
        return facingViewer(cameraX, cameraY, cameraZ, cameraOrientation, localX, localY, localZ, 0, rollRadians);
    }

    /** As above, with the text plane first turned by {@code yawRadians} so one end of a line sits slightly nearer. */
    public static LyricsWorldAnchor facingViewer(double cameraX, double cameraY, double cameraZ, Quaternionfc cameraOrientation,
                                                 float localX, float localY, float localZ, float yawRadians, float rollRadians) {
        Quaternionf cameraRotation = new Quaternionf(cameraOrientation).normalize();
        Vector3f offset = cameraRotation.transform(new Vector3f(localX, localY, localZ));
        Quaternionf facing = new Quaternionf(cameraRotation)
                .mul(new Quaternionf().rotationTo(0, 0, 1, -localX, -localY, -localZ))
                .rotateY(yawRadians)
                .rotateZ(rollRadians);
        return new LyricsWorldAnchor(cameraX + offset.x, cameraY + offset.y, cameraZ + offset.z, facing);
    }

    /** Subtract in double precision before converting to the renderer's float matrices. */
    public Matrix4f relativeTo(double cameraX, double cameraY, double cameraZ) {
        return new Matrix4f().translation((float) (x - cameraX), (float) (y - cameraY), (float) (z - cameraZ))
                .rotate(orientation);
    }
}
