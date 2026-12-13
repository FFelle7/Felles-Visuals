import dev.felle.visuals.cosmetics.ClothSim;
import java.util.Locale;

public class ClothBench {
    static double sample(ClothSim sim, int cap) {
        long start = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            sim.update(1f / 30, 0.25f, 3, 0, i < 50 ? 1 : -1,
                       0, 0, 0, false, ClothSim.Parameters.NATURAL, cap);
        }
        long elapsed = System.nanoTime() - start;
        if (!Float.isFinite(sim.z(5, 16))) throw new AssertionError("Invalid hem");
        return elapsed / 100_000.0;
    }

    public static void main(String[] args) {
        ClothSim world = new ClothSim(), preview = new ClothSim();
        System.out.println("batch,world_us,preview_us");
        for (int i = -20; i < 60; i++) {
            double a, b;
            if (i % 2 == 0) {
                a = sample(world, 12);
                b = sample(preview, 2);
            } else {
                b = sample(preview, 2);
                a = sample(world, 12);
            }
            if (i >= 0) System.out.printf(Locale.ROOT, "%d,%.3f,%.3f%n", i + 1, a, b);
        }
    }
}
