package dev.felle.visuals.surface;

/** Deterministic weather-history and continuous puddle placement checks; no Minecraft runtime required. */
public final class SurfaceWeatherTests {
    private static int checks;

    public static void main(String[] args) {
        localRainAndShelter();
        boundedHistoryAndReset();
        supportChangesAndUnseenDrying();
        continuousPlacement();
        System.out.println("Surface weather tests passed: " + checks + " checks");
    }

    private static void localRainAndShelter() {
        SurfaceWeatherState state = new SurfaceWeatherState(32);
        for (int i = 0; i < 800; i++) {
            state.advance(0.05f);
            state.observe(0, 64f, 0, true, 1, 1, 1, 1);
            state.observe(1, 64f, 0, false, 1, 1, 1, 1);
        }
        require(state.wetness(0, 64f, 0) > 0.98f, "Rain wets its exposed surface");
        require(state.wetness(1, 64f, 0) == 0f, "Sheltered ground stays dry");
        require(state.wetness(100, 64f, 0) == 0f, "Wetness does not follow the player into unseen ground");
    }

    private static void boundedHistoryAndReset() {
        SurfaceWeatherState state = new SurfaceWeatherState(24);
        for (int i = 0; i < 2000; i++) {
            state.advance(0.05f);
            state.observe(i, 64, -i, true, 1, 1, 1, 1);
            require(state.size() <= 24, "Travelling cannot grow the cache beyond its budget");
        }
        state.force(0.8f);
        require(state.wetness(1999, 64, -1999) > 0.79f, "Diagnostic force affects retained ground");
        state.clear();
        require(state.size() == 0 && state.wetness(1999, 64, -1999) == 0, "World reset clears all surface memory");
        state.observe(0, 0, 0, true, 0, 1, 1, 1);
        require(state.wetness(0, 0, 0) == 0, "World reset also clears forced diagnostic state");
    }

    private static void supportChangesAndUnseenDrying() {
        SurfaceWeatherState state = new SurfaceWeatherState(16);
        state.observe(0, 64, 0, true, 0, 1, 1, 1);
        state.force(1);
        state.advance(150);
        state.observe(0, 64, 0, false, 0, 1, 1, 1);
        require(state.wetness(0, 64, 0) < 0.01f, "Unobserved retained ground dries with elapsed time");
        state.force(1);
        state.observe(0, 65, 0, true, 0, 1, 1, 1);
        require(state.wetness(0, 65, 0) == 0, "Replacing support height resets old wetness");
        state.invalidate(0, 0);
        require(state.size() == 0, "Invalidation removes the affected column");
    }

    private static void continuousPlacement() {
        for (int i = -120; i <= 120; i++) {
            double x = i * 0.19, z = i * 0.071;
            float a = SurfaceWeatherState.patch(x - 0.00001, z);
            float b = SurfaceWeatherState.patch(x + 0.00001, z);
            require(Math.abs(a - b) < 0.001f, "Puddle field is continuous across block/tile boundaries");
            require(a >= 0 && a <= 1, "Puddle masks remain bounded");
        }
        require(SurfaceWeatherState.patch(12.5, -7.5) == SurfaceWeatherState.patch(12.5, -7.5), "Mask is stable in world coordinates");
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
