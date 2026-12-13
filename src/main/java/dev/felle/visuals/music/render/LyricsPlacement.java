package dev.felle.visuals.music.render;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * Deterministic composition policy, independent of rendering and the Minecraft world. Lines share one
 * loose stage above the crosshair and the horizon, alternating between an upper and a lower lane, so
 * the current line is always found in the same area rather than scattered across the sky.
 */
public final class LyricsPlacement {
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private LyricsPlacement() {}

    public record Plan(float distance, float screenX, float screenY, float rollRadians, float yawRadians,
                       float maxWidthFraction, float maxHeightFraction, float visualScale, boolean sky) {}

    /** Leave about three seconds of travel room in the direction of the phrase. Velocity is blocks per tick. */
    public static Plan accountForVelocity(Plan plan, double forwardVelocity) {
        if (!Double.isFinite(forwardVelocity) || forwardVelocity <= 0) return plan;
        float extra = (float) Math.min(forwardVelocity * 60.0, 80.0);
        return new Plan(plan.distance + extra, plan.screenX, plan.screenY, plan.rollRadians, plan.yawRadians,
                plan.maxWidthFraction, plan.maxHeightFraction, plan.visualScale, plan.sky);
    }

    /**
     * Estimated fraction above a flat, unobscured horizon. Pitch is positive looking down.
     * This deliberately does not claim to detect trees, buildings, caves or other occluders.
     */
    public static float estimatedSkyCoverage(float pitchDegrees, float projectionY) {
        if (!Float.isFinite(pitchDegrees) || !Float.isFinite(projectionY) || projectionY <= 0) return 0;
        return Math.clamp(0.5f - 0.5f * horizonY(pitchDegrees, projectionY), 0f, 1f);
    }

    /** On-screen height of a flat horizon (positive when looking down, which raises it above the crosshair). */
    static float horizonY(float pitchDegrees, float projectionY) {
        if (!Float.isFinite(pitchDegrees) || !Float.isFinite(projectionY) || projectionY <= 0) return 0;
        return (float) Math.tan(Math.toRadians(Math.clamp(pitchDegrees, -89f, 89f))) * projectionY;
    }

    /**
     * Placement of one line within the stage. {@code lineIndex < 0} is the centred title card spanning
     * both lanes. Even lines take the upper lane, odd lines the lower one.
     */
    public static Plan choose(LyricsPresentation look, long trackSeed, int lineIndex, float pitchDegrees, float projectionY,
                              float verticalPreference, boolean preferSky) {
        long stageSeed = mix(trackSeed);
        long lineSeed = mix(trackSeed + GOLDEN * (lineIndex + 2L));
        boolean title = lineIndex < 0;
        boolean upper = Math.floorMod(lineIndex, 2) == 0;
        float preference = Float.isFinite(verticalPreference) ? Math.clamp(verticalPreference * 0.12f, -0.08f, 0.08f) : 0;
        // Lift the stage so its lower lane clears the horizon, without leaving a downward view.
        float lowest = look.laneOffset() + look.laneHalfHeight();
        float center = Math.max(look.centerY() + preference, horizonY(pitchDegrees, projectionY) + lowest + 0.04f);
        center = Math.clamp(center, lowest + 0.08f, look.maxCenterY());
        float y = title ? center : center + (upper ? look.laneOffset() : -look.laneOffset());
        float x = title ? 0 : (upper ? -look.laneShiftX() : look.laneShiftX()) + signedUnit(lineSeed) * look.jitterX();
        boolean sky = preferSky && estimatedSkyCoverage(pitchDegrees, projectionY) >= 0.70f;
        // One tilt direction per song keeps both lanes parallel; the plane turn alternates for depth.
        float rollSign = (stageSeed & 1) == 0 ? 1 : -1;
        float roll = (float) Math.toRadians(rollSign * look.rollDegrees() * (0.7f + 0.3f * unit(lineSeed >>> 20)));
        float yaw = title ? 0 : (float) Math.toRadians((upper ? 1 : -1) * look.yawDegrees() * (0.6f + 0.4f * unit(lineSeed >>> 40)));
        float width = look.halfWidth() - Math.abs(x);
        float height = title ? lowest : look.laneHalfHeight();
        return new Plan(sky ? 64f : 8f, x, y, roll, yaw, width, height, look.textScale() * (sky ? 0.90f : 1.12f), sky);
    }

    /** Word by word reads as a small script just above the horizon, near the middle of the view, wrapping into short rows. */
    public static Plan wordByWord(Plan plan, float pitchDegrees, float projectionY) {
        float y = Math.min(plan.screenY, Math.max(plan.screenY - 0.24f, horizonY(pitchDegrees, projectionY) + 0.14f));
        return new Plan(plan.distance, plan.screenX * 0.35f, y, plan.rollRadians, plan.yawRadians, Math.min(plan.maxWidthFraction, 0.42f),
                plan.maxHeightFraction, plan.visualScale * 0.62f, plan.sky);
    }

    /** Reserve the actual projected corners after facing the viewer; wide FOVs need smaller groups. */
    public static Plan fitToView(Plan plan, float projectionX, float projectionY) {
        float halfWidth = plan.distance / projectionX, halfHeight = plan.distance / projectionY;
        Matrix4f relative = LyricsWorldAnchor.facingViewer(0, 0, 0, new Quaternionf(),
                plan.screenX * halfWidth, plan.screenY * halfHeight, -plan.distance, plan.yawRadians, plan.rollRadians)
                .relativeTo(0, 0, 0);
        float fit = 1f;
        Vector3f corner = new Vector3f();
        for (int attempt = 0; attempt < 24; attempt++) {
            boolean inside = true;
            for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                corner.set(sx * halfWidth * plan.maxWidthFraction * fit, sy * halfHeight * plan.maxHeightFraction * fit, 0);
                relative.transformPosition(corner);
                if (corner.z >= -0.1f || Math.abs(projectionX * corner.x / -corner.z) > 0.90f
                        || Math.abs(projectionY * corner.y / -corner.z) > 0.90f) inside = false;
            }
            if (inside) break;
            fit *= 0.90f;
        }
        return new Plan(plan.distance, plan.screenX, plan.screenY, plan.rollRadians, plan.yawRadians,
                plan.maxWidthFraction * fit, plan.maxHeightFraction * fit, plan.visualScale, plan.sky);
    }

    /**
     * Whether new lines can still join a stage whose centre sits at {@code (x, y, z)} relative to the
     * camera: it must be ahead at a similar distance, above the crosshair and not off to one side.
     */
    public static boolean stageInView(float x, float y, float z, Quaternionfc cameraOrientation, float projectionX,
                                      float projectionY, float stageDistance, float minScreenY) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return false;
        Vector3f view = new Quaternionf(cameraOrientation).conjugate().transform(new Vector3f(x, y, z));
        float depth = -view.z;
        if (!(depth > stageDistance * 0.45f) || !(depth < stageDistance * 1.8f)) return false;
        float screenX = projectionX * view.x / depth, screenY = projectionY * view.y / depth;
        return Math.abs(screenX) < 0.6f && screenY > minScreenY && screenY < 0.85f;
    }

    /**
     * Static depth of a word in -1..1. Neighbours differ gently, so moving around the words gives
     * natural parallax without adjacent words crossing each other.
     */
    public static float wordDepth(int lineIndex, int wordIndex) {
        float wave = (float) Math.sin(wordIndex * 1.1 + lineIndex * 2.3);
        return 0.7f * wave + 0.3f * signedUnit(mix(0x51ED27L * (lineIndex + 7L) + wordIndex));
    }

    private static float unit(long bits) { return (bits & 1023) / 1023f; }
    private static float signedUnit(long bits) { return unit(bits >>> 11) * 2 - 1; }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
