package dev.felle.visuals.music.render;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Physical placement invariants, independent of Minecraft or an OpenGL context. */
public final class LyricsWorldAnchorTests {
    public static void main(String[] args) {
        Quaternionf facing = new Quaternionf().rotateY((float) (Math.PI / 2));
        LyricsWorldAnchor anchor = new LyricsWorldAnchor(10, 64, 20, facing, 0, 1, -4);
        Vector3f first = anchor.relativeTo(10, 64, 20).transformPosition(new Vector3f());
        close(first.x + 10, 6, "Captured yaw rotates the four-block placement into the world");
        close(first.y + 64, 65, "Vertical placement stays in the captured frame");
        close(first.z + 20, 20, "Anchor placement does not change the other world axis");

        Vector3f localLetter = new Vector3f(0.7f, -0.3f, 0.1f);
        Vector3f original = anchor.relativeTo(10, 64, 20).transformPosition(new Vector3f(localLetter)).add(10, 64, 20);
        Vector3f afterWalking = anchor.relativeTo(17, 66, 8).transformPosition(new Vector3f(localLetter)).add(17, 66, 8);
        close(afterWalking.distance(original), 0, "Walking must not move the same letter in the world");

        // Camera-turn input belongs to the view matrix, never to the captured object transform.
        facing.rotateX(1.1f).rotateY(-0.8f);
        Vector3f afterTurning = anchor.relativeTo(17, 66, 8).transformPosition(new Vector3f(localLetter)).add(17, 66, 8);
        close(afterTurning.distance(original), 0, "Turning or mutating the capture quaternion must not rotate the anchor");

        Matrix4f farView = anchor.relativeTo(10, 64, 12);
        Matrix4f nearView = anchor.relativeTo(10, 64, 19);
        close(farView.getScale(new Vector3f()).distance(nearView.getScale(new Vector3f())), 0,
                "Walking closer must not resize the physical text to compensate");

        LyricsWorldAnchor distant = new LyricsWorldAnchor(29_999_999.25, 64, -29_999_999.5,
                new Quaternionf(), 0, 0, -4);
        Vector3f precise = distant.relativeTo(29_999_999.5, 64.125, -29_999_999.75).transformPosition(new Vector3f());
        close(precise.x, -0.25f, "Large coordinates preserve sub-block X precision");
        close(precise.y, -0.125f, "Large coordinates preserve sub-block Y precision");
        close(precise.z, -3.75f, "Large coordinates preserve sub-block Z precision");

        placementPolicy();
        velocityPlacement();
        facesViewer();
        visibleCompositionBounds();
        stageReuse();
        wordDepth();
        System.out.println("Lyrics world anchor tests passed: placement, translation, rotation, size, precision, sky policy, composition bounds, facing, stage reuse, word depth");
    }

    private static void velocityPlacement() {
        LyricsPlacement.Plan base = LyricsPlacement.choose(LyricsPresentation.CINEMATIC, 1, 0, 0, 1, 0, false);
        close(LyricsPlacement.accountForVelocity(base, 0).distance(), 8, "Standing still retains the normal distance");
        close(LyricsPlacement.accountForVelocity(base, -0.3).distance(), 8, "Moving away does not push lyrics farther");
        close(LyricsPlacement.accountForVelocity(base, 0.3).distance(), 26, "Forward movement adds three seconds of travel room");
        close(LyricsPlacement.accountForVelocity(base, 10).distance(), 88, "Extreme speed is bounded");
        close(LyricsPlacement.accountForVelocity(base, Double.NaN).distance(), 8, "Invalid velocity is ignored");
    }

    private static void placementPolicy() {
        float projectionY = 1f / (float) Math.tan(Math.toRadians(70) / 2);
        check(LyricsPlacement.estimatedSkyCoverage(-20, projectionY) > 0.70f, "An upward view estimates mostly sky");
        close(LyricsPlacement.estimatedSkyCoverage(0, projectionY), 0.5f, "A level view estimates half sky");
        check(LyricsPlacement.estimatedSkyCoverage(25, projectionY) < 0.25f, "A downward view must stay close");
        check(LyricsPlacement.estimatedSkyCoverage(Float.NaN, projectionY) == 0, "Invalid camera data must not prefer sky");
        for (LyricsPresentation look : new LyricsPresentation[] {LyricsPresentation.CINEMATIC, LyricsPresentation.AMBIENT})
            for (int line = 0; line < 16; line++) for (float pitch : new float[] {-25, 0, 10, 30, 70}) {
                LyricsPlacement.Plan plan = LyricsPlacement.choose(look, 6317, line, pitch, projectionY, 0.15f, true);
                LyricsPlacement.Plan close = LyricsPlacement.choose(look, 6317, line, pitch, projectionY, 0.15f, false);
                check(!close.sky() && close.distance() == 8f, "Nearby placement sits eight blocks away");
                if (pitch == -25) check(plan.sky() && plan.distance() == 64f, "Sky preference places a phrase 64 blocks away");
                check(close.visualScale() > plan.visualScale() || !plan.sky(), "Far phrases stay slightly smaller");
                float bottom = plan.screenY() - plan.maxHeightFraction(), top = plan.screenY() + plan.maxHeightFraction();
                check(bottom > 0.05f, "Lines stay above the crosshair: " + bottom + " at pitch " + pitch);
                check(top < 0.9f, "Lines stay inside the top of the view: " + top);
                check(Math.abs(plan.screenX()) <= look.laneShiftX() + look.jitterX() + 1e-5f,
                        "Lines move within one loose area instead of scattering");
                check(Math.abs(Math.toDegrees(plan.rollRadians())) <= look.rollDegrees() + 1e-3f
                        && Math.abs(Math.toDegrees(plan.yawRadians())) <= look.yawDegrees() + 1e-3f, "Subtle tilt only");
                check(plan.equals(LyricsPlacement.choose(look, 6317, line, pitch, projectionY, 0.15f, true)),
                        "The same phrase must not choose a fresh placement per frame");
                LyricsPlacement.Plan next = LyricsPlacement.choose(look, 6317, line + 1, pitch, projectionY, 0.15f, true);
                check(Math.abs(plan.screenY() - next.screenY()) >= plan.maxHeightFraction() + next.maxHeightFraction() - 1e-5f,
                        "Successive phrases take separate lanes, so the previous line never overlaps the active one");
                float horizon = (float) Math.tan(Math.toRadians(pitch)) * projectionY;
                if (pitch <= 10) check(bottom > horizon, "Lines sit above a flat horizon: " + bottom + " <= " + horizon);
            }
        LyricsPlacement.Plan ambient = LyricsPlacement.choose(LyricsPresentation.AMBIENT, 6317, 3, 0, projectionY, 0, false);
        LyricsPlacement.Plan cinematic = LyricsPlacement.choose(LyricsPresentation.CINEMATIC, 6317, 3, 0, projectionY, 0, false);
        check(ambient.screenY() - ambient.maxHeightFraction() > 0.3f, "Ambient keeps clear of the centre of the screen");
        check(ambient.visualScale() < cinematic.visualScale() && ambient.maxWidthFraction() < cinematic.maxWidthFraction(),
                "Ambient lettering is smaller");
        check(Math.abs(ambient.yawRadians()) < Math.abs(cinematic.yawRadians()), "Cinematic has the stronger depth");
    }

    private static void facesViewer() {
        Quaternionf capture = new Quaternionf().rotateY(1.2f).rotateX(-0.3f);
        LyricsWorldAnchor anchor = LyricsWorldAnchor.facingViewer(10, 64, -20, capture, 2, 1.5f, -5, 0.1f);
        Matrix4f relative = anchor.relativeTo(10, 64, -20);
        Vector3f origin = relative.transformPosition(new Vector3f());
        Vector3f normal = relative.transformDirection(new Vector3f(0, 0, 1)).normalize();
        close(normal.dot(new Vector3f(origin).negate().normalize()), 1, "Off-axis text faces the captured viewer even with roll");
        Vector3f originalLetter = relative.transformPosition(new Vector3f(0.8f, 0.2f, 0)).add(10, 64, -20);
        capture.rotateY(0.7f);
        Vector3f movedViewLetter = anchor.relativeTo(12, 66, -18).transformPosition(new Vector3f(0.8f, 0.2f, 0)).add(12, 66, -18);
        close(originalLetter.distance(movedViewLetter), 0, "Off-axis placement stays fixed after movement and turns");
    }

    private static void visibleCompositionBounds() {
        for (float fov : new float[] {40, 70, 100}) for (float aspect : new float[] {1f, 16f / 9f, 2.4f}) {
            Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, 0.05f, 1000f);
            for (int line = 0; line < 16; line++) for (float pitch : new float[] {0, -20, -70}) {
                LyricsPresentation look = (line & 1) == 0 ? LyricsPresentation.CINEMATIC : LyricsPresentation.AMBIENT;
                LyricsPlacement.Plan plan = LyricsPlacement.fitToView(
                        LyricsPlacement.choose(look, 71933, line, pitch, projection.m11(), 0.9f, true), projection.m00(), projection.m11());
                float halfHeight = plan.distance() / projection.m11(), halfWidth = plan.distance() / projection.m00();
                LyricsWorldAnchor anchor = LyricsWorldAnchor.facingViewer(0, 0, 0, new Quaternionf(),
                        plan.screenX() * halfWidth, plan.screenY() * halfHeight, -plan.distance(), plan.yawRadians(), plan.rollRadians());
                Matrix4f clip = new Matrix4f(projection).mul(anchor.relativeTo(0, 0, 0));
                for (int sx : new int[] {-1, 1}) for (int sy : new int[] {-1, 1}) {
                    Vector3f corner = clip.transformProject(new Vector3f(sx * halfWidth * plan.maxWidthFraction(),
                            sy * halfHeight * plan.maxHeightFraction(), 0));
                    check(Math.abs(corner.x) < 0.98f && Math.abs(corner.y) < 0.98f && Math.abs(corner.z) < 1,
                            "Settled phrase bounds must fit the spawn view: " + corner + " at FOV " + fov + " aspect " + aspect);
                }
            }
        }
    }

    private static void stageReuse() {
        float projectionY = 1f / (float) Math.tan(Math.toRadians(70) / 2), projectionX = projectionY / (16f / 9f);
        float distance = 8, centerY = 0.38f * distance / projectionY;
        Quaternionf level = new Quaternionf();
        check(LyricsPlacement.stageInView(0, centerY, -distance, level, projectionX, projectionY, distance, 0.21f),
                "A stage just captured is in view");
        check(LyricsPlacement.stageInView(0.4f, centerY, -distance, new Quaternionf().rotateY(0.04f), projectionX, projectionY, distance, 0.21f),
                "Small head turns keep new lines in the same area");
        check(!LyricsPlacement.stageInView(0, centerY, -distance, new Quaternionf().rotateY(1.2f), projectionX, projectionY, distance, 0.21f),
                "Turning away starts a fresh stage ahead");
        check(!LyricsPlacement.stageInView(0, centerY, -distance, new Quaternionf().rotateX(0.35f), projectionX, projectionY, distance, 0.21f),
                "Looking up past the stage starts a fresh stage above the crosshair");
        check(!LyricsPlacement.stageInView(0, centerY * 0.3f, -distance * 0.3f, level, projectionX, projectionY, distance, 0.21f),
                "Walking into the stage starts a fresh one");
        check(!LyricsPlacement.stageInView(0, centerY, distance, level, projectionX, projectionY, distance, 0.21f),
                "A stage behind the camera is never reused");
        check(!LyricsPlacement.stageInView(Float.NaN, 0, -distance, level, projectionX, projectionY, distance, 0.21f), "Invalid stage");
    }

    private static void wordDepth() {
        for (int line = 0; line < 32; line++) for (int word = 0; word < 12; word++) {
            float depth = LyricsPlacement.wordDepth(line, word);
            check(depth >= -1 && depth <= 1, "Word depth is bounded");
            check(depth == LyricsPlacement.wordDepth(line, word), "Word depth is stable per frame");
            check(Math.abs(depth - LyricsPlacement.wordDepth(line, word + 1)) <= 1.4f, "Neighbouring words differ gently");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void close(float actual, float expected, String message) {
        if (Math.abs(actual - expected) > 0.0001f) throw new AssertionError(message + ": " + actual + " != " + expected);
    }
}
