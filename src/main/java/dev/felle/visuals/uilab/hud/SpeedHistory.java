package dev.felle.visuals.uilab.hud;

/** Four seconds at 20 ticks/s. Each column holds a four-tick average. */
final class SpeedHistory {
    static final int COLUMNS = 20;
    private final float[] values = new float[COLUMNS];
    private int next, ticks;
    private float sum;

    void add(float speed) {
        sum += speed;
        if (++ticks != 4) return;
        values[next] = sum * 0.25f;
        next = (next + 1) % COLUMNS;
        ticks = 0;
        sum = 0;
    }

    float at(int i) { return values[(next + i) % COLUMNS]; }

    void clear() {
        java.util.Arrays.fill(values, 0);
        sum = 0;
        ticks = next = 0;
    }
}
