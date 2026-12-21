package dev.felle.visuals.cosmetics;

import java.util.function.BooleanSupplier;
import static java.lang.Math.*;

/** Local test collection. The host supplies the authenticated role, never a saved preference. */
public final class FounderEffects {
    public static final String FOUNDER = "FOUNDER", PRISM = "PRISM_REWARD";
    private static volatile BooleanSupplier access = () -> false;
    public static void register(BooleanSupplier check) { access = check; }
    public static boolean allowed() { return access.getAsBoolean(); }
    private static volatile java.util.function.Predicate<java.util.UUID> peers = id -> false;
    /** The host says which other players hold the authenticated role. */
    public static void registerPeers(java.util.function.Predicate<java.util.UUID> check) { peers = check; }
    public static boolean founder(java.util.UUID player) { return player != null && peers.test(player); }
    public static boolean special(String id) { return FOUNDER.equals(id) || PRISM.equals(id); }

    private static final float[] FRONT = {0,0,1}, UP = {0,1,0};
    private static final int AQUA = 0x28EEFF, ICE = 0xC8FAFF, GOLD = 0xFFBD55, ROYAL_GOLD = 0xFFE28A, IRIS = 0xA579FF;
    private static final int VANE = 17;
    private FounderEffects() {}

    // Original eight independently hinged crystal vanes on either side (zero new custom models).
    static void wings(FxWriter fx, float t, boolean prism) {
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 8; i++) {
                float u = i/7f;
                double wave = sin(t*(prism ? 3.2 : 2.1)-u*2.7);
                double angle = -0.83 + u*1.83 + wave*(prism ? 0.16 : 0.065);
                double fold = 0.36 + 0.24*cos(t*2.1-u*1.6);
                double reach = 1.62 - 0.71*u + (prism ? 0.13*wave : 0);
                float[] root = {side*(0.075f+0.06f*(1-u)), -0.12f+0.42f*u, 0.16f};
                float[] tip = {side*(float)(0.13+reach*cos(angle)*cos(fold)), (float)(reach*sin(angle)),
                        (float)(0.18+reach*cos(angle)*sin(fold))};
                int color = prism ? (i%3 == 0 ? GOLD : IRIS) : (i%3 == 0 ? ROYAL_GOLD : i%2 == 0 ? AQUA : ICE);
                fx.strip(root, tip, 0.093f, 0.178f, FRONT, VANE, i, color, 0.98f);
                if (i%2 == 0) fx.sprite(tip, 0.052f, 1.3f, FxWriter.SHARD, i, color, 0.94f);
            }
        }
    }

    // Original five-point diadem wrapping the front of the midnight headband.
    static void band(FxWriter fx, float t) {
        for (int i = -2; i <= 2; i++) {
            float x = i*0.093f;
            float[] base = {x, -0.335f, -0.299f};
            float[] tip = {x*1.12f, -0.49f - (i == 0 ? 0.085f : abs(i)*0.014f), -0.306f};
            int color = i == 0 ? ROYAL_GOLD : i%2 == 0 ? AQUA : ICE;
            fx.strip(base, tip, 0.031f, 0.063f, FRONT, VANE, abs(i), color, 1f);
        }
        fx.sprite(new float[]{0,-0.41f,-0.32f}, 0.043f, 1.2f, FxWriter.STAR, 0, ROYAL_GOLD, (float)(0.75+0.24*sin(t*3)));
    }

    // Interrupted orbital arcs with moving keystones.
    static void aura(FxWriter fx, float t, boolean prism) {
        for (int ring = 0; ring < 2; ring++) {
            int color = prism ? (ring == 0 ? IRIS : GOLD) : (ring == 0 ? AQUA : GOLD);
            double phase = t*(ring == 0 ? 0.83 : -0.67);
            float[] prev = null;
            for (int i = 0; i <= 48; i++) {
                double a = phase + i*PI/24;
                double r = prism ? 0.74 : ring == 0 ? 0.68 : 0.39;
                double y = prism ? 0.48+0.78*sin(a+ring*PI) : (ring == 0 ? 1.29 : -0.69)+0.105*sin(a+phase*0.4);
                float[] at = {(float)(r*cos(a)), (float)y, (float)(r*sin(a))};
                if (i%12 < 9 && prev != null && i%12 != 0) {
                    fx.strip(prev, at, 0.038f, 0.038f, UP, FxWriter.LINE, i, color, 0.88f);
                    fx.strip(prev, at, 0.016f, 0.016f, UP, FxWriter.LINE, i, 0xFFFFFF, 0.90f);
                    fx.strip(prev, at, 0.038f, 0.038f, FRONT, FxWriter.LINE, i, color, 0.88f);
                    fx.strip(prev, at, 0.016f, 0.016f, FRONT, FxWriter.LINE, i, 0xFFFFFF, 0.90f);
                }
                if (i%12 == 10) {
                    fx.sprite(at, 0.095f, 1.65f, FxWriter.SHARD, i, color, 1f);
                    fx.sprite(at, 0.125f, 1f, FxWriter.GLOW, i, color, 0.46f);
                }
                prev = at;
            }
        }
    }
}
