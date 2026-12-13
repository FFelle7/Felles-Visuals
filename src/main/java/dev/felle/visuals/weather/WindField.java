package dev.felle.visuals.weather;

import java.util.random.RandomGenerator;

/**
 * Wind you can feel: a direction that wanders slowly, a steady base and gusts that swell and die away.
 * Storms blow harder and gust more often. Pure state, advanced in seconds; no Minecraft types.
 */
public final class WindField {
    private final RandomGenerator random;
    private double time, nextTurnAt, nextGustAt, gustEndAt;
    private float angle, angleTarget, gust, gustTarget, strength;
    private double offsetX, offsetZ;

    public WindField(RandomGenerator random) {
        this.random = random;
        angle = angleTarget = (float) (random.nextDouble() * Math.PI * 2);
        nextGustAt = 3 + random.nextDouble() * 5;
    }

    /**
     * @param base how exposed you are: 1 at sea level under open sky, more up high, less where there is no weather
     * @param storm thunder level (0..1); @param weather rain/snow level (0..1)
     */
    public void update(float dt, float base, float storm, float weather) {
        time += dt;
        if (time >= nextTurnAt) {
            angleTarget += (float) ((random.nextDouble() - 0.5) * (0.8 + storm));
            nextTurnAt = time + 18 + random.nextDouble() * 35;
        }
        angle += (angleTarget - angle) * Math.min(1f, dt * 0.06f);
        if (time >= nextGustAt) {
            gustTarget = 0.35f + 0.65f * random.nextFloat();
            gustEndAt = time + 1.2 + random.nextDouble() * (2.5 + storm * 2);
            nextGustAt = gustEndAt + 2.5 + random.nextDouble() * (9 - 6 * storm);
        }
        if (time >= gustEndAt) gustTarget = 0f;
        // Gusts arrive faster than they fade, like real ones.
        gust += (gustTarget - gust) * Math.min(1f, dt * (gustTarget > gust ? 1.8f : 0.6f));
        // A breeze on clear days, steady gusts in rain, gales in a storm.
        float target = base <= 0f ? 0f : base * (0.3f + 0.35f * weather + 0.35f * storm) * (0.7f + 0.75f * gust);
        strength += (target - strength) * Math.min(1f, dt * 1.2f);
        offsetX += Math.cos(angle) * strength * dt;
        offsetZ += Math.sin(angle) * strength * dt;
    }

    /** Overall wind, roughly 0..1.3 with gusts. */
    public float strength() { return strength; }
    public float gust() { return gust; }
    public float dirX() { return (float) Math.cos(angle); }
    public float dirZ() { return (float) Math.sin(angle); }
    /** Integrated travel (strength x seconds) along x and z; clouds and snow drift by this, so they never jump. */
    public double offsetX() { return offsetX; }
    public double offsetZ() { return offsetZ; }
}
