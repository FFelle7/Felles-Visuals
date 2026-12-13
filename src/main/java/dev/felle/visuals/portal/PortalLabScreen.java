package dev.felle.visuals.portal;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.SwatchControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import dev.felle.visuals.ui.lab.LabShell;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.screens.Screen;

/**
 * Nether and End portals with depth: a framed portal on the stage that you look into from an angle (drag), the
 * looks and colours of each kind, and what travelling through feels like, played on the stage on demand.
 */
public final class PortalLabScreen extends LabShell<PortalLabScreen.State> {
    private static final int ACCENT = 0xB45CFF;
    private static final int[] BRIGHT = {0xB45CFF, 0xFF4FD8, 0xFF3B3B, 0xFF8A2A, 0xFFD27A, 0x3FD98A, 0x8FE3FF, 0x2E8BFF, 0xF2F2FF, 0x1A1020};
    private static final int[] DEEP = {0x3A0E8A, 0x5A0A3A, 0x4A0505, 0x4A1A00, 0x3A2A05, 0x05301A, 0x2A1450, 0x0A1A4A, 0x404060, 0x050208};
    private static final float TRAVEL_SECONDS = 3f;

    /** Everything the lab edits, as one value for undo. */
    public record State(boolean netherEnabled, boolean endEnabled, PortalSettings.Look netherLook, PortalSettings.Look endLook, int netherColor,
                        int netherColor2, int endColor, int endColor2, float speed, float depth, float glow, float shimmer,
                        PortalSettings.Entry entry, boolean loadingScreen, boolean arrival) {}

    private final PortalSettings s = Portals.settings();
    private boolean showEnd;
    private float travel = -1f;

    public PortalLabScreen(Screen parent) {
        super(parent, "Portal Lab", "Portals with depth, and what travelling through them looks like", ACCENT);
        setViewTarget(-18f, 6f, 1f);
    }

    @Override protected State snapshot() {
        return new State(s.netherEnabled, s.endEnabled, s.netherLook, s.endLook, s.netherColor, s.netherColor2, s.endColor, s.endColor2,
            s.speed, s.depth, s.glow, s.shimmer, s.entry, s.loadingScreen, s.arrival);
    }

    @Override protected void restore(State st) {
        s.netherEnabled = st.netherEnabled(); s.endEnabled = st.endEnabled(); s.netherLook = st.netherLook(); s.endLook = st.endLook();
        s.netherColor = st.netherColor(); s.netherColor2 = st.netherColor2(); s.endColor = st.endColor(); s.endColor2 = st.endColor2();
        s.speed = st.speed(); s.depth = st.depth(); s.glow = st.glow(); s.shimmer = st.shimmer();
        s.entry = st.entry(); s.loadingScreen = st.loadingScreen(); s.arrival = st.arrival();
    }

    @Override protected void save() { Portals.save(); }

    @Override protected void resetView() { setViewTarget(-18f, 6f, 1f); }

    // ------------------------------------------------------------------ controls

    @Override protected void buildLayout(List<Object> layout) {
        List<PortalSettings.Look> looks = List.of(PortalSettings.Look.values());
        layout.add(new Header("Nether portals"));
        layout.add(new Row("Upgrade", "Draw Nether portals with depth and your look.", new ToggleControl(() -> s.netherEnabled, v -> { s.netherEnabled = v; showEnd = false; })));
        layout.add(new Row("Look", "What swirls inside.", new SegmentedControl<>(looks, l -> l.label, () -> s.netherLook, v -> { s.netherLook = v; showEnd = false; })));
        layout.add(new Row("Glow colour", "The bright light inside and round the edge.", swatches(BRIGHT, () -> s.netherColor, c -> { s.netherColor = c; showEnd = false; })));
        layout.add(new Row("Deep colour", "The colour of its depths.", swatches(DEEP, () -> s.netherColor2, c -> { s.netherColor2 = c; showEnd = false; })));
        layout.add(new Header("End portals"));
        layout.add(new Row("Upgrade", "Draw End portals with depth and your look.", new ToggleControl(() -> s.endEnabled, v -> { s.endEnabled = v; showEnd = true; })));
        layout.add(new Row("Look", "What lies beneath the surface.", new SegmentedControl<>(looks, l -> l.label, () -> s.endLook, v -> { s.endLook = v; showEnd = true; })));
        layout.add(new Row("Glow colour", "Stars, light and the edge.", swatches(BRIGHT, () -> s.endColor, c -> { s.endColor = c; showEnd = true; })));
        layout.add(new Row("Deep colour", "The colour of its depths.", swatches(DEEP, () -> s.endColor2, c -> { s.endColor2 = c; showEnd = true; })));
        layout.add(new Header("Feel"));
        layout.add(new Row("Swirl speed", "How fast the inside moves.", new SliderControl(0, 4, 0.05, () -> s.speed, v -> s.speed = (float) v, v -> fmt("%.2f×", v))));
        layout.add(new Row("Depth", "How far the inside seems to go back as you look across it.", new SliderControl(0, 2, 0.05, () -> s.depth, v -> s.depth = (float) v, v -> fmt("%.2f×", v))));
        layout.add(new Row("Edge glow", "Light gathering along the frame.", new SliderControl(0, 2, 0.05, () -> s.glow, v -> s.glow = (float) v, v -> fmt("%.2f×", v))));
        layout.add(new Row("Shimmer", "Heat-haze ripples, strongest near the frame.", new SliderControl(0, 1, 0.05, () -> s.shimmer, v -> s.shimmer = (float) v,
            v -> Math.round(v * 100) + "%")));
        layout.add(new Header("Travel"));
        layout.add(new Row("Entering", "What fills the screen while you stand in a Nether portal.",
            new SegmentedControl<>(List.of(PortalSettings.Entry.values()), e -> e.label, () -> s.entry, v -> s.entry = v)));
        layout.add(new Row("Loading screen", "Fly down the portal's tunnel while the next dimension loads.", new ToggleControl(() -> s.loadingScreen, v -> s.loadingScreen = v)));
        layout.add(new Row("Arrival", "The tunnel clears from the middle out as you arrive.", new ToggleControl(() -> s.arrival, v -> s.arrival = v)));
    }

    private static String fmt(String pattern, double v) { return String.format(Locale.ROOT, pattern, v); }

    private static SwatchControl swatches(int[] palette, IntSupplier get, IntConsumer set) {
        int[][] themes = Arrays.stream(palette).mapToObj(c -> new int[] {(c >>> 16 & 255) + (c >>> 8 & 255) + (c & 255) > 600 ? 0x9AA4B5 : 0xFFFFFF, c})
            .toArray(int[][]::new);
        return new SwatchControl(themes, () -> {
            for (int i = 0; i < palette.length; i++) if (palette[i] == get.getAsInt()) return i;
            return -1;
        }, i -> set.accept(palette[i]));
    }

    @Override protected List<Chip> chips() {
        return List.of(
            new Chip(() -> showEnd ? "End" : "Nether", 56, "Show the Nether or the End portal.", () -> showEnd = !showEnd, false),
            new Chip(() -> "Travel", 52, "Play stepping through: the tunnel builds up, then clears as you arrive.", () -> travel = 0f, false));
    }

    @Override protected String idleHint() { return "Drag to look into the portal from an angle · scroll to zoom · Ctrl+Z undo"; }

    // ------------------------------------------------------------------ stage

    @Override protected void drawStage(UiContext ui, Stage stage, float dt) {
        float look = Math.clamp(yaw, -75f, 75f), tilt = Math.clamp(pitch, -60f, 60f);
        // A Nether portal is 2 wide and 3 tall inside; an End portal is a 3 by 3 pool, shown as a square window.
        float h = stage.h() * 0.62f * zoom, w = showEnd ? h : h * 2f / 3f;
        // Turning narrows the window as a real one would; the shader shifts the depths to match.
        float shownW = w * (0.35f + 0.65f * (float) Math.cos(Math.toRadians(look)));
        float shownH = h * (0.35f + 0.65f * (float) Math.cos(Math.toRadians(tilt)));
        float x = stage.x() + (stage.w() - shownW) / 2f, y = stage.y() + (stage.h() - shownH) / 2f - 6;
        float frame = Math.max(6f, shownH * 0.06f);
        int frameTop = showEnd ? 0xFF6E7A5A : 0xFF2A1F3D, frameBottom = showEnd ? 0xFF3E4632 : 0xFF120B1E;
        Glass.glow(ui.g(), x - frame, y - frame, shownW + frame * 2, shownH + frame * 2, 18,
            ui.c(Glass.withAlpha(showEnd ? s.endColor : s.netherColor, 60)));
        Glass.gradient(ui.g(), x - frame, y - frame, shownW + frame * 2, shownH + frame * 2, 4, ui.c(frameTop), ui.c(frameBottom));
        boolean enabled = showEnd ? s.endEnabled : s.netherEnabled;
        if (enabled) {
            Portals.drawPreview(ui.g(), showEnd, Math.round(x), Math.round(y), Math.round(shownW), Math.round(shownH), look, tilt);
        } else {
            Glass.rect(ui.g(), x, y, shownW, shownH, 2, ui.c(showEnd ? 0xFF05060C : 0xFF5A1EA8));
            ui.centered("Vanilla", x + shownW / 2, y + shownH / 2 - 4, UiContext.TEXT_DIM);
        }
        if (travel >= 0f) {
            travel += dt;
            float t = travel / TRAVEL_SECONDS;
            // Builds for 40%, holds, then clears from the middle like an arrival.
            float strength = t < 0.4f ? t / 0.4f : t < 0.55f ? 1f : 1f - (t - 0.55f) / 0.45f;
            if (t >= 1f) travel = -1f;
            else Portals.drawOverlay(ui.g(), showEnd, s.entry == PortalSettings.Entry.VEIL, Math.round(stage.x()), Math.round(stage.y()),
                Math.round(stage.w()), Math.round(stage.h()), Math.clamp(strength, 0f, 1f));
        }
        ui.text(showEnd ? "End portal" : "Nether portal", stage.x() + 10, stage.y() + 8, UiContext.TEXT_DIM);
    }
}
