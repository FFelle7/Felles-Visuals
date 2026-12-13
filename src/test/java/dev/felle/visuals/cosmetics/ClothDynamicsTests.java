package dev.felle.visuals.cosmetics;

/** Deterministic behavioral checks; runnable without Minecraft or native rendering. */
public final class ClothDynamicsTests {
    private static int checks;
    private static final ClothSim.Parameters NATURAL = ClothSim.Parameters.NATURAL;

    public static void main(String[] args) {
        restingAndPins();
        quietWindMovesHem();
        ClothSim stream = new ClothSim();
        run(stream, 3f, 120, 0, 5, 0, 0, 0, 0, 0, false);
        float twist = stream.z(0, 16) - stream.z(10, 16);
        run(stream, .25f, 120, 0, 5, 0, 0, 0, 0, 0, false);
        check(Math.abs(stream.z(0, 16) - stream.z(10, 16) - twist) > .003f, "Free corners ripple under steady airflow");
        startStopAndLanding();
        turnIsFrameIndependent();
        independentMaterialControls();
        resetAndAdversarialInputs();
        System.out.println("Cloth dynamics: " + checks + " checks passed");
    }

    private static void restingAndPins() {
        ClothSim sim = new ClothSim();
        run(sim, 2f, 120, 0, 0, 0, 0, 0, 0, 0, false);
        for (int c = 0; c < ClothSim.COLUMNS; c++) {
            check(Math.abs(sim.y(c, 0)) < 1e-6f, "Shoulders remain attached");
            check(Math.abs(sim.z(c, 0) - .05f) < 1e-6f, "Shoulder back anchor");
        }
        check(sim.y(5, 16) > .85f && sim.y(5, 16) < 1.05f, "Cape retains length at rest");
        finiteAndBounded(sim);
    }

    private static void quietWindMovesHem() {
        ClothSim calm = new ClothSim(), breeze = new ClothSim();
        run(calm, 2f, 120, 0, 0, 0, 0, 0, 0, 0, false);
        run(breeze, 2f, 120, .25f, .25f, 0, 0, 0, 0, 0, false);
        check(distance(calm, breeze) > .006f, "Quiet wind must not be killed by a hard dead zone");
        check(distance(calm, breeze) < .35f, "Quiet wind stays restrained");
    }

    private static void startStopAndLanding() {
        ClothSim calm = new ClothSim(), moving = new ClothSim();
        run(calm, 1f, 120, 0, 0, 0, 0, 0, 0, 0, false);
        run(moving, .25f, 120, 0, 2f, 0, 0, 0, -8f, 0, false);
        run(moving, .75f, 120, 0, 2f, 0, 0, 0, 0, 0, false);
        check(moving.z(5, 16) > calm.z(5, 16) + .025f, "Walking streams the hem behind the body");
        float beforeStop = moving.z(5, 16);
        run(moving, .1f, 120, 0, 0, 0, 0, 0, 12f, 0, false);
        check(Math.abs(moving.z(5, 16) - beforeStop) > .002f, "Stopping changes the cape trajectory");
        ClothSim landing = new ClothSim();
        run(landing, .5f, 120, 0, 0, -6f, 0, 0, 0, 0, false);
        run(landing, .08f, 120, 0, 0, 0, 0, 0, 0, 30f, false);
        finiteAndBounded(landing);
        run(moving, 6f, 120, 0, 0, 0, 0, 0, 0, 0, false);
        check(Math.abs(moving.x(5, 16)) < .10f, "Movement settles without endless sideways sway");
    }

    private static void turnIsFrameIndependent() {
        ClothSim at30 = turnFixture(30), at60 = turnFixture(60), at144 = turnFixture(144);
        check(distance(at30, at60) < .035f, "Turn trajectory agrees at 30 and 60 fps");
        check(distance(at60, at144) < .035f, "Turn trajectory agrees at 60 and 144 fps");
        finiteAndBounded(at30); finiteAndBounded(at144);
    }

    private static ClothSim turnFixture(int fps) {
        ClothSim sim = new ClothSim();
        run(sim, 1f, fps, 0, .4f, 0, 0, 0, 0, 0, false);
        run(sim, .5f, fps, 0, .4f, 0, 1.8f, 0, 0, 0, false);
        run(sim, .5f, fps, 0, .4f, 0, 0, 0, 0, 0, false);
        return sim;
    }

    private static void resetAndAdversarialInputs() {
        ClothSim sim = new ClothSim();
        run(sim, 2f, 60, 5, 7, -8, 8, 30, -30, 30, true);
        finiteAndBounded(sim);
        sim.reset();
        ClothSim fresh = new ClothSim();
        run(sim, .5f, 60, .2f, .5f, 0, .3f, 0, 0, 0, false);
        run(fresh, .5f, 60, .2f, .5f, 0, .3f, 0, 0, 0, false);
        check(distance(sim, fresh) < 1e-6f, "Reset clears momentum, timestep and input filters");
        sim.update(Float.NaN, Float.NaN, 0, 0, 0, 0, 0, 0, false, NATURAL);
        finiteAndBounded(sim);
        for (int i = 0; i < 300; i++) sim.update(.1f, 1000, -1000, -1000, 1000, 1000, -1000, 1000, true, NATURAL);
        finiteAndBounded(sim);
    }

    private static void independentMaterialControls() {
        ClothSim light = new ClothSim(), heavy = new ClothSim(), still = new ClothSim();
        ClothSim.Parameters lightFabric = new ClothSim.Parameters(.5f, .65f, .45f, .55f, 1f);
        ClothSim.Parameters heavyFabric = new ClothSim.Parameters(2f, .65f, .45f, .55f, 1f);
        for (int i = 0; i < 240; i++) {
            light.update(1f / 120, .3f, 1f, 0, 0, 0, 0, 0, false, lightFabric);
            heavy.update(1f / 120, .3f, 1f, 0, 0, 0, 0, 0, false, heavyFabric);
            still.update(1f / 120, 0, 0, 0, 0, 0, 0, 0, false, NATURAL);
        }
        check(distance(still, light) > distance(still, heavy) * 1.2f, "Heavier cloth resists the same breeze");
        ClothSim turning = new ClothSim(), turnOff = new ClothSim();
        ClothSim.Parameters noTurn = new ClothSim.Parameters(1f, .65f, .45f, 0f, 1f);
        for (int i = 0; i < 60; i++) {
            turning.update(1f / 120, 0, 0, 0, 2f, 0, 0, 0, false, NATURAL);
            turnOff.update(1f / 120, 0, 0, 0, 2f, 0, 0, 0, false, noTurn);
        }
        check(distance(turning, turnOff) > .001f, "Turn response controls angular inertia independently");
        finiteAndBounded(light); finiteAndBounded(heavy);
    }

    private static void run(ClothSim sim, float seconds, int fps, float airX, float airZ, float vertical,
                            float turnRate, float ax, float az, float ay, boolean crouching) {
        int frames = Math.round(seconds * fps);
        for (int i = 0; i < frames; i++) sim.update(seconds / frames, airX, airZ, vertical, turnRate, ax, az, ay, crouching, NATURAL);
    }

    private static float distance(ClothSim a, ClothSim b) {
        float sum = 0;
        for (int r = 1; r < ClothSim.ROWS; r++) for (int c = 0; c < ClothSim.COLUMNS; c++) {
            float dx = a.x(c, r) - b.x(c, r), dy = a.y(c, r) - b.y(c, r), dz = a.z(c, r) - b.z(c, r);
            sum += (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return sum / ((ClothSim.ROWS - 1) * ClothSim.COLUMNS);
    }

    private static void finiteAndBounded(ClothSim sim) {
        for (int r = 0; r < ClothSim.ROWS; r++) for (int c = 0; c < ClothSim.COLUMNS; c++) {
            float x = sim.x(c, r), y = sim.y(c, r), z = sim.z(c, r);
            check(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "Finite cloth positions");
            check(x * x + y * y + z * z < 2.5f, "Cape remains attached under extreme input");
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
