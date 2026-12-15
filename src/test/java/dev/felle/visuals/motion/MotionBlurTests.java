package dev.felle.visuals.motion;

/** The motion blur maths: response curve, frame-rate independence, engines and share codes. Runs without the game. */
public final class MotionBlurTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        var dir = java.nio.file.Files.createTempDirectory("motion-recovery-");
        var file = dir.resolve("fellesvisuals-motion.json");
        var backup = dir.resolve("fellesvisuals-motion.json.unreadable");
        try {
            String bad = "{\"enabled\":true,\"streak\":1.1,\"fly\":{},\"engine\":\"HYBRID\"}";
            java.nio.file.Files.writeString(file, bad);
            var fixed = MotionBlur.read(file);
            check(fixed.enabled && near(fixed.streak, 1.1f) && fixed.engine == MotionBlur.Engine.HYBRID, "Recover independent fields");
            check(java.nio.file.Files.readString(file).equals(bad), "Recovery must not write on launch");
            fixed.fly = 0.6f;
            MotionBlur.write(file, fixed);
            check(java.nio.file.Files.readString(backup).equals(bad), "Undo copy retained");
            check(near(MotionBlur.read(file).fly, 0.6f), "Repair survives restart");
        } finally {
            java.nio.file.Files.deleteIfExists(backup);
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(dir);
        }
        MotionBlur.Config c = new MotionBlur.Config();
        c.curve = new float[] {0f, 0.2f, 0.5f, 0.8f, 1f};
        check(near(MotionBlur.curveAt(c.curve, 0f), 0f) && near(MotionBlur.curveAt(c.curve, 180f), 0.5f), "Curve passes through its points");
        check(MotionBlur.curveAt(c.curve, 120f) > 0.2f && MotionBlur.curveAt(c.curve, 120f) < 0.5f, "Curve blends between points");
        check(near(MotionBlur.curveAt(c.curve, 5000f), 1f), "Beyond a flick stays at the last point");

        // One second of blending at 60 fps and at 144 fps must fade the trail by the same amount.
        c.engine = MotionBlur.Engine.TEMPORAL;
        check(!MotionBlur.usesHistory(c) && !MotionBlur.usesReprojection(c), "Disabled blur retains no camera resources");
        c.enabled = true;
        check(MotionBlur.usesHistory(c) && !MotionBlur.usesReprojection(c), "Blend only needs frame history");
        c.engine = MotionBlur.Engine.HYBRID;
        check(MotionBlur.usesHistory(c) && MotionBlur.usesReprojection(c), "Hybrid needs both camera paths");
        c.engine = MotionBlur.Engine.TEMPORAL;
        c.strength = 1f;
        double at60 = Math.pow(MotionBlur.keep(c, 0.7f, 1f / 60f), 60), at144 = Math.pow(MotionBlur.keep(c, 0.7f, 1f / 144f), 144);
        check(Math.abs(at60 - at144) < 1e-4, "The trail lasts the same time at any frame rate");
        check(MotionBlur.keep(c, 0f, 1f / 60f) == 0f, "No response, no blend");

        c.engine = MotionBlur.Engine.DIRECTIONAL;
        check(!MotionBlur.usesHistory(c) && MotionBlur.usesReprojection(c), "Switching to streak releases frame history");
        check(MotionBlur.keep(c, 1f, 1f / 60f) == 0f, "The directional engine keeps no history");
        float[] s = MotionBlur.streak(c, 1f, 300f, 0f, 70f, 16f / 9f);
        check(s[0] > 0f && s[1] == 0f, "A sideways turn streaks sideways");
        c.engine = MotionBlur.Engine.TEMPORAL;
        check(MotionBlur.streak(c, 1f, 300f, 0f, 70f, 16f / 9f)[0] == 0f, "The frame blend draws no streak");

        c.combatClarity = 1f;
        check(MotionBlur.response(c, 800f, 0f, true) == 0f, "Full combat clarity removes blur while fighting");
        c.combatClarity = 0f;
        check(MotionBlur.response(c, 0f, 0.6f, false) >= 0.6f, "Moving alone can bring blur");

        MotionBlur.PRESETS.get(2).applyTo(c);
        String code = MotionBlur.shareCode(c);
        MotionBlur.Config back = MotionBlur.fromShareCode(code);
        check(back != null && back.engine == c.engine && near(back.streak, c.streak) && back.preset.equals(c.preset), "Share codes round-trip");
        check(MotionBlur.fromShareCode("hello") == null && MotionBlur.fromShareCode("FVMB1:!!!") == null, "Other text is refused");
        check(MotionBlur.cameraCut(180, 0) && MotionBlur.cameraCut(0, 80) && !MotionBlur.cameraCut(359, 1), "Cut detection respects wraparound");
        var source = new MotionBlur.FrameSource();
        Object view = new Object();
        var engine = MotionBlur.Engine.HYBRID;
        check(source.changed(view, engine, 1, 2560, 1440), "First frame seeds camera");
        check(!source.changed(view, engine, 1, 2560, 1440), "Same scene reprojects");
        check(source.changed(view, engine, 1, 1280, 800), "Resize invalidates old projection");
        check(!source.changed(view, engine, 1, 1280, 800), "New projection usable next frame");
        check(source.changed(view, engine, 2, 1280, 800), "Spectator switch at same location cuts");
        check(source.changed(view, MotionBlur.Engine.TEMPORAL, 2, 1280, 800), "Engine transition cuts");
        check(source.changed(new Object(), MotionBlur.Engine.TEMPORAL, 2, 1280, 800), "Camera perspective cuts");
        c.edgeGuard = Float.NaN; c.softness = 3;
        c.normalize();
        check(near(c.edgeGuard, 0.85f) && near(c.softness, 1f), "Shutter settings recover and clamp");
        MotionBlur.preset("Glide").applyTo(c);
        back = MotionBlur.fromShareCode(MotionBlur.shareCode(c));
        check(back != null && near(back.edgeGuard, 1f) && near(back.softness, 0.94f), "Glide preserves its shutter");
        MotionBlur.adopt(c);
        check(near(MotionBlur.CONFIG.softness, c.softness) && near(MotionBlur.CONFIG.edgeGuard, c.edgeGuard), "Import applies both controls");
        System.out.println("Motion blur: " + checks + " checks passed");
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-4f; }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
