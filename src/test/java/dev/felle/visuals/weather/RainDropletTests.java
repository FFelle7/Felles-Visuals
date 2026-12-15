package dev.felle.visuals.weather;

import java.util.SplittableRandom;

/** Behavioural checks for rain droplets that spring off the ground and off entities. No game or GPU required. */
public final class RainDropletTests {
    private static int checks;

    public static void main(String[] args) {
        RainDroplets pool = new RainDroplets(2);
        check(!pool.hasWork(), "starts asleep");
        for (int pass = 0; pass < 3; pass++) {
            pool.add(0, 0, 0, 0, 1, 0, -1, 0.02f, 0.04f, -1);
            check(pool.hasWork(), "a drop wakes an empty pool");
            if (pass == 1) pool.clear();
            else pool.step(0.03f);
            check(!pool.hasWork() && pool.count() == 0, "last drop expired or cleared");
        }
        risesAndFallsUnderGravity();
        bouncesOnceThenStops();
        fadesAtTheEnd();
        oldestIsReplacedWhenFull();
        aLongFrameNeverTunnelsThroughTheFloor();
        aCrownStartsAtTheImpactAndSpraysOutward();
        longRunStaysBoundedAndFinite();
        System.out.println("Rain droplet tests passed: " + checks + " checks");
    }

    private static void risesAndFallsUnderGravity() {
        RainDroplets pool = new RainDroplets(8);
        pool.add(0, 0, 0, 0, 2f, 0, 0f, 2f, 0.04f, 0xFFFFFFFF);
        double peak = 0;
        for (int i = 0; i < 40; i++) {
            pool.step(0.01f);
            peak = Math.max(peak, pool.y(0));
        }
        double expected = 2.0 * 2.0 / (2 * RainDroplets.GRAVITY);
        check(Math.abs(peak - expected) < 0.02, "peak height follows v squared over two g: " + peak + " vs " + expected);
        check(pool.vy(0) < 0, "falling again after the peak");
    }

    private static void bouncesOnceThenStops() {
        RainDroplets pool = new RainDroplets(8);
        pool.add(0, 0.1, 0, 0.3f, -1f, 0, 0f, 3f, 0.04f, 0xFFFFFFFF);
        float firstDown = -1f;
        pool.step(0.1f);
        check(pool.alive(0), "alive after the first contact (it bounces)");
        check(pool.vy(0) > 0 && pool.vy(0) < -firstDown, "the bounce is up and weaker than the fall: " + pool.vy(0));
        check(pool.y(0) >= 0, "never below the floor");
        for (int i = 0; i < 60 && pool.alive(0); i++) pool.step(0.02f);
        check(!pool.alive(0), "it comes down a second time and is gone");
    }

    private static void fadesAtTheEnd() {
        RainDroplets pool = new RainDroplets(4);
        pool.add(0, 5, 0, 0, 0, 0, -10f, 1f, 0.04f, 0xFFFFFFFF);
        check(pool.alpha(0) > 0.95f, "fully there at birth");
        for (int i = 0; i < 50; i++) pool.step(0.01f);
        check(pool.alpha(0) > 0.95f, "still full at half life");
        for (int i = 0; i < 45; i++) pool.step(0.01f);
        check(pool.alpha(0) < 0.4f && pool.alpha(0) > 0f, "fading near the end: " + pool.alpha(0));
        for (int i = 0; i < 20; i++) pool.step(0.01f);
        check(!pool.alive(0) && pool.alpha(0) == 0f, "gone after its life");
    }

    private static void oldestIsReplacedWhenFull() {
        RainDroplets pool = new RainDroplets(10);
        for (int i = 0; i < 25; i++) pool.add(i, 0, 0, 0, 1f, 0, -10f, 5f, 0.04f, 0xFFFFFFFF);
        check(pool.count() == 10, "never more than its capacity: " + pool.count());
        double oldest = Double.MAX_VALUE;
        for (int i = 0; i < pool.capacity(); i++) oldest = Math.min(oldest, pool.x(i));
        check(oldest == 15, "the ten newest remain: " + oldest);
    }

    private static void aLongFrameNeverTunnelsThroughTheFloor() {
        RainDroplets pool = new RainDroplets(4);
        pool.add(0, 1, 0.1, 0, -40f, 0, 0f, 5f, 0.04f, 0xFFFFFFFF);
        pool.step(3f); // a hitch of three seconds is treated as a tenth
        check(pool.y(0) >= 0 && Double.isFinite(pool.y(0)), "stays above the floor after a hitch: " + pool.y(0));
    }

    private static void aCrownStartsAtTheImpactAndSpraysOutward() {
        RainDroplets pool = new RainDroplets(64);
        SplittableRandom random = new SplittableRandom(7);
        RainDroplets.crown(pool, random, 10.5, 64.0, -3.25, 4, 0xFFC8C8C8);
        check(pool.count() == 4, "four droplets: " + pool.count());
        for (int i = 0; i < pool.capacity(); i++) {
            if (!pool.alive(i)) continue;
            check(Math.abs(pool.x(i) - 10.5) < 0.06 && Math.abs(pool.z(i) + 3.25) < 0.06 && pool.y(i) >= 64.0, "born at the impact");
            check(pool.vy(i) > 0.8f && pool.vy(i) < 3f, "thrown upward: " + pool.vy(i));
            float horizontal = (float) Math.hypot(pool.vx(i), pool.vz(i));
            check(horizontal > 0.05f && horizontal < 1f, "and out to the side: " + horizontal);
            check(pool.size(i) >= 0.035f && pool.size(i) <= 0.09f, "small: " + pool.size(i));
        }
    }

    private static void longRunStaysBoundedAndFinite() {
        RainDroplets pool = new RainDroplets(200);
        SplittableRandom random = new SplittableRandom(99);
        for (int frame = 0; frame < 3000; frame++) {
            for (int k = 0; k < 6; k++) {
                RainDroplets.crown(pool, random, random.nextDouble() * 16, 3.0, random.nextDouble() * 16, 2 + random.nextInt(3), 0xFFFFFFFF);
            }
            pool.step(1f / 60f);
            check(pool.count() <= 200, "bounded");
        }
        for (int i = 0; i < pool.capacity(); i++) {
            check(Double.isFinite(pool.x(i)) && Double.isFinite(pool.y(i)) && Double.isFinite(pool.z(i)), "finite");
            if (pool.alive(i)) check(pool.y(i) >= 3.0 - 1e-6, "above the floor");
        }
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
