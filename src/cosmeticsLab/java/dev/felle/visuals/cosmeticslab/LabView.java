package dev.felle.visuals.cosmeticslab;

/** Camera and backdrop of the studio view; read every frame by {@link LabScreen}, written by lab commands. */
final class LabView {
    /** Degrees; 0 faces the camera, 180 shows the back. */
    volatile float yaw = 160f;
    /** Degrees the camera looks up from below; negative looks down from above (checked against captures). */
    volatile float pitch = 0f;
    volatile float zoom = 1f;
    /** Blocks to raise the player in frame (negative lowers). */
    volatile float lift = 0f;
    /** Turntable speed in degrees per second. */
    volatile float spin = 0f;
    volatile int background = 0xFF2B2F36;
    /** Off draws the player with a clear skin: only the cosmetics show, for exact masks. */
    volatile boolean body = true;
}
