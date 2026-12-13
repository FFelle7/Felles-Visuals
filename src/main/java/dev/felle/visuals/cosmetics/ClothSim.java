package dev.felle.visuals.cosmetics;

/**
 * Fixed-step, shoulder-attached cloth. Distances are blocks; y points down and z away from the back.
 * Inputs are velocities/accelerations, never impulses applied once per rendered frame.
 */
public final class ClothSim {
    public static final int COLUMNS = 11, ROWS = 17;
    public static final float WIDTH = 10f / 16f, LENGTH = 1f;
    private static final float STEP = 1f / 120f, STEP_SQ = STEP * STEP, DX = WIDTH / (COLUMNS - 1), DY = LENGTH / (ROWS - 1);
    private static final float INV_STEP = 120f;
    private static final float INPUT_BLEND = 1f - (float) Math.exp(-STEP * 12f);
    private static final float LEAN_BLEND = 1f - (float) Math.exp(-STEP * 10f);
    private static final float DIAG = (float) Math.sqrt(DX * DX + DY * DY);
    private static final float[] ROW_EXPOSURE = new float[ROWS];
    static {
        for (int r = 0; r < ROWS; r++) {
            ROW_EXPOSURE[r] = .35f + .65f * (r / (float) (ROWS - 1));
        }
    }

    /** Independent material/response controls; pure Java so dynamics can be tested without Minecraft. */
    public record Parameters(float weight, float stiffness, float damping, float turnResponse, float movementResponse) {
        public static final Parameters NATURAL = new Parameters(1f, .65f, .45f, .55f, 1f);
        public Parameters {
            weight = bounded(weight, .3f, 3f, 1f);
            stiffness = bounded(stiffness, 0f, 1f, .65f);
            damping = bounded(damping, 0f, 1f, .45f);
            turnResponse = bounded(turnResponse, 0f, 2f, .55f);
            movementResponse = bounded(movementResponse, 0f, 2f, 1f);
        }
    }

    final float[] x = new float[COLUMNS * ROWS], y = new float[COLUMNS * ROWS], z = new float[COLUMNS * ROWS];
    private final float[] px = new float[x.length], py = new float[x.length], pz = new float[x.length];
    private float ripplePhase, accumulator, backLean, airSide, airBack, vertical, angularVelocity, accelerationSide, accelerationBack, accelerationUp;

    public ClothSim() { reset(); }

    public void reset() {
        ripplePhase = accumulator = backLean = airSide = airBack = vertical = angularVelocity = accelerationSide = accelerationBack = accelerationUp = 0f;
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLUMNS; c++) {
            int i = r * COLUMNS + c;
            x[i] = px[i] = -WIDTH / 2 + c * DX;
            y[i] = py[i] = r * DY;
            z[i] = pz[i] = .05f + r * .008f;
        }
    }

    /** Compatibility entry point for previews/tests that supply a turn delta rather than a turn rate. */
    public void update(float dt, float airX, float airZ, float fall, float turn, boolean crouching, float sway) {
        if (!Float.isFinite(dt) || dt <= 0f) return;
        update(dt, airX * sway, airZ * sway, fall, turn / dt, 0, 0, 0, crouching, Parameters.NATURAL);
    }

    /**
     * @param turnRate radians per second, measured from body orientation
     * @param ax shoulder acceleration in body side axis, blocks/s squared
     * @param az shoulder acceleration away from the back, blocks/s squared
     * @param ay shoulder acceleration upward, blocks/s squared; inertial cloth motion points downward
     */
    public void update(float dt, float airX, float airZ, float fall, float turnRate, float ax, float az, float ay,
                       boolean crouching, Parameters parameters) {
        update(dt, airX, airZ, fall, turnRate, ax, az, ay, crouching, parameters, 12);
    }

    /**
     * As above, advancing at most {@code maxSteps} steps of 1/120 s. Fewer than the elapsed time needs plays the
     * cloth in slow motion instead of catching up: what menu previews want, where dozens of capes share a frame.
     */
    public void update(float dt, float airX, float airZ, float fall, float turnRate, float ax, float az, float ay,
                       boolean crouching, Parameters parameters, int maxSteps) {
        if (!Float.isFinite(dt) || dt <= 0f) return;
        Parameters p = parameters == null ? Parameters.NATURAL : parameters;
        dt = Math.min(dt, .1f);
        // Time the capped steps cannot cover is dropped, not owed to the next update.
        accumulator = Math.min(accumulator + dt, maxSteps * STEP);
        int steps = 0;
        while (accumulator + 1e-7f >= STEP && steps++ < maxSteps) {
            accumulator = Math.max(0f, accumulator - STEP);
            // Filtering advances by simulation time, keeping the result stable at different render rates.
            airSide += (bounded(airX, -8, 8, 0) - airSide) * INPUT_BLEND;
            airBack += (bounded(airZ, -6, 10, 0) - airBack) * INPUT_BLEND;
            vertical += (bounded(fall, -12, 8, 0) - vertical) * INPUT_BLEND;
            accelerationSide += (bounded(ax, -30, 30, 0) - accelerationSide) * INPUT_BLEND;
            accelerationBack += (bounded(az, -30, 30, 0) - accelerationBack) * INPUT_BLEND;
            accelerationUp += (bounded(ay, -40, 40, 0) - accelerationUp) * INPUT_BLEND;
            float previousTurn = angularVelocity;
            angularVelocity += (bounded(turnRate, -6, 6, 0) - angularVelocity) * INPUT_BLEND;
            float turnAcceleration = bounded((angularVelocity - previousTurn) * INV_STEP, -35, 35, 0);
            backLean += ((crouching ? .42f : 0f) - backLean) * LEAN_BLEND;
            step(p, turnAcceleration);
        }
    }

    private void step(Parameters p, float turnAcceleration) {
        float damping = (float) Math.exp(-(1.0f + 3.4f * p.damping) * STEP);
        float falling = Math.max(0f, -vertical);
        float gravity = 9.8f + Math.max(0f, vertical) * .5f - Math.min(5.5f, falling * .55f);
        float airZ = airBack + falling * .65f;
        float invWeight = 1f / p.weight;
        float airSideScale = airSide * .95f * invWeight;
        float airZScale = airZ * 2.1f * invWeight;
        float moveResp = p.movementResponse;
        float accSideScale = accelerationSide * .40f * moveResp;
        float accUpScale = accelerationUp * .38f * moveResp;
        float accBackScale = accelerationBack * .55f * moveResp;
        float turnScale = turnAcceleration * p.turnResponse * .8f;
        // Airflow drives a wave down the fabric. The load dies away in still air
        // and the two free corners respond slightly out of phase.
        float flow = Math.min(8f, (float) Math.hypot(airZ, airSide));
        ripplePhase = (ripplePhase + STEP * (6f + flow * 1.25f)) % (float) (2 * Math.PI);
        float pressure = flow * invWeight * (1f - .6f * p.stiffness);
        float centrifugal = angularVelocity * angularVelocity * p.turnResponse * .12f;
        for (int r = 1; r < ROWS; r++) {
            float exposure = ROW_EXPOSURE[r];
            float length = r / (float) (ROWS - 1);
            float load = pressure * length * length;
            float wave = load * (float) Math.sin(ripplePhase - 5f * length);
            float twist = load * (float) Math.cos(ripplePhase - 4f * length);
            float baseFx = airSideScale * exposure - accSideScale * exposure;
            float baseFy = gravity + accUpScale * exposure;
            float baseFz = airZScale * exposure - accBackScale * exposure;
            int rowBase = r * COLUMNS;
            for (int c = 0; c < COLUMNS; c++) {
                int i = rowBase + c;
                float xi = x[i], yi = y[i], zi = z[i];
                float vx = (xi - px[i]) * damping, vy = (yi - py[i]) * damping, vz = (zi - pz[i]) * damping;
                px[i] = xi; py[i] = yi; pz[i] = zi;
                float zOff = zi - .05f;
                float fx = baseFx - turnScale * zOff + xi * centrifugal;
                float fz = baseFz + turnScale * xi + zOff * centrifugal;
                float across = 2f * c / (COLUMNS - 1) - 1f;
                fz += wave * (.65f + .55f * across * across) + twist * across * .75f;
                x[i] = xi + vx + fx * STEP_SQ;
                y[i] = yi + vy + baseFy * STEP_SQ;
                z[i] = zi + vz + fz * STEP_SQ;
            }
        }
        for (int iteration = 0; iteration < 6; iteration++) {
            for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLUMNS; c++) {
                int i = r * COLUMNS + c;
                if (c + 1 < COLUMNS) constrain(i, i + 1, DX, 1f, false);
                if (r + 1 < ROWS) constrain(i, i + COLUMNS, DY, 1f, false);
                if (r + 1 < ROWS && c + 1 < COLUMNS) {
                    constrain(i, i + COLUMNS + 1, DIAG, .85f, false);
                    constrain(i + 1, i + COLUMNS, DIAG, .85f, false);
                }
                // Bend resistance fades toward the hem, allowing folds without collapsing into a rope.
                float upper = 1f - r / (float) (ROWS - 1);
                float bend = (.04f + .25f * p.stiffness) * (.28f + .72f * upper);
                if (c + 2 < COLUMNS) constrain(i, i + 2, DX * 2, bend * 1.5f, true);
                if (r + 2 < ROWS) constrain(i, i + COLUMNS * 2, DY * 2, bend, true);
            }
            pin();
            collide();
        }
    }

    private void constrain(int a, int b, float rest, float stiffness, boolean compressionOnly) {
        float dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1e-6f || compressionOnly && length >= rest) return;
        float correction = (length - rest) / length * stiffness;
        boolean pinnedA = a < COLUMNS, pinnedB = b < COLUMNS;
        float wa = pinnedA ? 0f : pinnedB ? 1f : .5f, wb = pinnedB ? 0f : pinnedA ? 1f : .5f;
        x[a] += dx * correction * wa; y[a] += dy * correction * wa; z[a] += dz * correction * wa;
        x[b] -= dx * correction * wb; y[b] -= dy * correction * wb; z[b] -= dz * correction * wb;
    }

    private void pin() {
        for (int c = 0; c < COLUMNS; c++) { x[c] = -WIDTH / 2 + c * DX; y[c] = 0f; z[c] = .05f; }
    }

    /** Rounded back/leg sections allow tangential motion around the sides of the body. */
    private void collide() {
        for (int i = COLUMNS; i < x.length; i++) {
            float width = y[i] < .72f ? .36f : .29f;
            float normalizedX = x[i] / width;
            if (Math.abs(normalizedX) >= 1f || y[i] < -.05f) continue;
            float round = (float) Math.sqrt(Math.max(0f, 1f - normalizedX * normalizedX));
            float back = y[i] < .72f ? -.09f + .14f * round : -.11f + .12f * round;
            float boundary = back + Math.max(0f, Math.min(y[i], .95f)) * backLean;
            if (z[i] < boundary) {
                z[i] = boundary;
                // Remove inward normal velocity, retaining lateral movement so contact does not glue the fabric.
                if (pz[i] < boundary) pz[i] = boundary;
            }
        }
    }

    private static float bounded(float value, float min, float max, float fallback) {
        return Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
    }

    public float x(int column, int row) { return x[row * COLUMNS + column]; }
    public float y(int column, int row) { return y[row * COLUMNS + column]; }
    public float z(int column, int row) { return z[row * COLUMNS + column]; }
}
