package dev.felle.visuals.cosmetics.hat;

/**
 * Where a hat sits, relative to the top centre of the head: offsets in blocks (head space: y down, -z the face),
 * turns in degrees (pitch tips the front down, yaw turns it, roll leans it sideways) and a size multiplier.
 */
public record HatTransform(float x, float y, float z, float pitch, float yaw, float roll, float scale) {
    public static final HatTransform DEFAULT = new HatTransform(0, 0, 0, 0, 0, 0, 1);
    public static final float MAX_OFFSET = 0.75f, MIN_SCALE = 0.2f, MAX_SCALE = 4f;

    public HatTransform withX(float v) { return new HatTransform(v, y, z, pitch, yaw, roll, scale); }
    public HatTransform withY(float v) { return new HatTransform(x, v, z, pitch, yaw, roll, scale); }
    public HatTransform withZ(float v) { return new HatTransform(x, y, v, pitch, yaw, roll, scale); }
    public HatTransform withPitch(float v) { return new HatTransform(x, y, z, v, yaw, roll, scale); }
    public HatTransform withYaw(float v) { return new HatTransform(x, y, z, pitch, v, roll, scale); }
    public HatTransform withRoll(float v) { return new HatTransform(x, y, z, pitch, yaw, v, scale); }
    public HatTransform withScale(float v) { return new HatTransform(x, y, z, pitch, yaw, roll, v); }

    /** The same placement moved by a step in head space. */
    public HatTransform moved(float dx, float dy, float dz) { return new HatTransform(x + dx, y + dy, z + dz, pitch, yaw, roll, scale).sanitized(); }

    /** Finite, in range, angles wrapped to -180..180: safe to render whatever a file or a drag produced. */
    public HatTransform sanitized() {
        return new HatTransform(offset(x), offset(y), offset(z), angle(pitch), angle(yaw), angle(roll),
            Float.isFinite(scale) ? Math.clamp(scale, MIN_SCALE, MAX_SCALE) : 1f);
    }

    private static float offset(float v) { return Float.isFinite(v) ? Math.clamp(v, -MAX_OFFSET, MAX_OFFSET) : 0f; }

    private static float angle(float v) {
        if (!Float.isFinite(v)) return 0f;
        float wrapped = ((v + 180f) % 360f + 360f) % 360f - 180f;
        return wrapped == -180f && v > 0 ? 180f : wrapped;
    }
}
