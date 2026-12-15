package dev.felle.visuals;

public final class EffectGuardTests {
    public static void main(String[] args) {
        levelTiming();
        gradeIsolation();
        int[] calls = {0, 0};
        var log = java.util.logging.Logger.getLogger("FellesVisuals");
        var level = log.getLevel();
        try {
            log.setLevel(java.util.logging.Level.OFF);
            if (EffectGuard.CAPES.run(calls, c -> { c[0]++; throw new IllegalStateException("fixture"); }))
                throw new AssertionError("current render pass continued");
            for (int i = 0; i < 10; i++) {
                if (!EffectGuard.CAPES.run(calls, c -> c[0]++)) throw new AssertionError("next pass blocked");
                EffectGuard.SYNC.run(calls, c -> c[1]++);
            }
            if (calls[0] != 1 || calls[1] != 10) throw new AssertionError("fault isolation");
            if (!EffectGuard.paused().equals("capes")) throw new AssertionError("incorrect report");
            EffectGuard.retry();
            if (!EffectGuard.paused().isEmpty()) throw new AssertionError("stale report");
            EffectGuard.CAPES.run(calls, c -> c[0]++);
            if (calls[0] != 2) throw new AssertionError("retry failed");
            var guard = EffectGuard.COLOR_LIGHT;
            var cause = new IllegalStateException("light flood");
            guard.pause(cause, () -> {
                if (!guard.isPaused()) throw new AssertionError("cleanup allowed new work");
                throw new IllegalStateException("mesh invalidation");
            });
            guard.pause(cause, () -> { throw new AssertionError("duplicate cleanup"); });
            if (cause.getSuppressed().length != 1 || !EffectGuard.paused().equals("color light"))
                throw new AssertionError("lost cause or duplicate warning");
            EffectGuard.retry();
            if (guard.isPaused()) throw new AssertionError("lighting did not retry");
            for (var pass : new EffectGuard[]{EffectGuard.WET_REFLECTIONS, EffectGuard.POST, EffectGuard.ENTITY_REFLECTIONS}) {
                int[] resources = {1};
                if (pass.run(resources, r -> { throw new IllegalStateException("fixture"); }, () -> {
                        if (!pass.isPaused()) throw new AssertionError("not paused before cleanup");
                        resources[0]--;
                    })) throw new AssertionError("continued a broken pass");
                if (!pass.run(resources, r -> r[0]++, () -> resources[0]--) || resources[0] != 0)
                    throw new AssertionError("resubmission or double cleanup");
                if (!EffectGuard.paused().equals(pass.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ')))
                    throw new AssertionError("missing failed pass from status");
                EffectGuard.retry();
                pass.run(resources, r -> r[0]++);
                if (resources[0] != 1) throw new AssertionError("failed retry");
            }
            var expected = new AssertionError("fatal");
            try {
                EffectGuard.SYNC.run(calls, c -> { throw expected; });
                throw new AssertionError("fatal error swallowed");
            } catch (AssertionError actual) {
                if (actual != expected) throw actual;
            }
        } finally {
            EffectGuard.retry();
            log.setLevel(level);
        }
        System.out.println("Effect clock, grade isolation and fault recovery passed");
    }

    private static void levelTiming() {
        long second = 1_000_000_000L;
        double born = WorldEffectClock.elapsed(0, 999 * second);
        double after = WorldEffectClock.elapsed(0, 1002 * second);
        if (Math.abs(after - born - 3) > 1e-8) throw new AssertionError("shaft age wrapped before expiry");
        if (WorldEffectClock.elapsed(0, 1010 * second) - born <= 10) throw new AssertionError("shaft never expired");
        long start = Long.MAX_VALUE - second;
        if (Math.abs(WorldEffectClock.elapsed(start, start + 2 * second) - 2) > 1e-8)
            throw new AssertionError("nanoTime rollover");
    }

    private static void gradeIsolation() {
        var look = new dev.felle.visuals.ambience.AmbiencePost.Look();
        look.tintR = look.tintG = look.tintB = look.saturation = look.contrast = 0.4f;
        look.mistR = look.mistG = look.mistB = 0.3f;
        look.heat = look.heatBand = look.vignette = look.strength = look.glow = look.wobble = look.bloom = 1;
        look.liftR = look.liftG = look.liftB = look.mist = 0.8f;
        look.temporalMix = 0.25f;
        look.clearGrade();
        if (look.tintR != 1 || look.tintG != 1 || look.tintB != 1 || look.saturation != 1 || look.contrast != 1
                || look.mistR != 1 || look.mistG != 1 || look.mistB != 1)
            throw new AssertionError("old colour grade survived");
        if (look.heat != 0 || look.heatBand != 0 || look.vignette != 0 || look.strength != 0 || look.glow != 0
                || look.wobble != 0 || look.bloom != 0 || look.liftR != 0 || look.liftG != 0 || look.liftB != 0 || look.mist != 0)
            throw new AssertionError("old dimension survived");
        if (look.temporalMix != 0.25f) throw new AssertionError("tick reset render-owned state");
    }
}
