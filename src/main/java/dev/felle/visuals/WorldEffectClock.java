package dev.felle.visuals;

/** Level-local time for animation and expiry. A wrapped phase cannot also serve as a birth timestamp. */
public final class WorldEffectClock {
    private static long start = System.nanoTime();

    private WorldEffectClock() {}

    static void reset() { start = System.nanoTime(); }

    public static double seconds() { return seconds(System.nanoTime()); }

    public static double seconds(long now) { return elapsed(start, now); }

    static double elapsed(long origin, long now) { return (now - origin) * 1.0e-9; }
}
