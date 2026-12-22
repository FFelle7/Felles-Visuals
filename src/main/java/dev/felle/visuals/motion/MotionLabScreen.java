package dev.felle.visuals.motion;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import dev.felle.visuals.ui.lab.InfoControl;
import dev.felle.visuals.ui.lab.LabShell;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/**
 * The Motion Testing Studio: a moving scene (walking, sprinting, a 180° flick, strafing round a target, elytra
 * flight) blurred with the game's own maths, an A/B split against the sharp picture, slow motion and simulated
 * frame rates, beside the engines, presets, response curve, per-action amounts and the sharp zone.
 */
public final class MotionLabScreen extends LabShell<MotionLabScreen.State> {
    private static final int ACCENT = 0x80D8FF, MAX_TRAIL = 16;
    private static final float FOV = 70f, EYE = 1.62f;

    /** The whole profile as a value (its share code) for undo. */
    public record State(boolean enabled, String profile) {}

    /** A repeatable bit of movement: where the camera is and which way it looks at time t. */
    enum Scenario {
        WALK("Walking"), SPRINT("Sprinting"), FLICK("180° flick"), STRAFE("Strafing"), ELYTRA("Elytra");
        final String label;
        Scenario(String label) { this.label = label; }

        float yaw(float t) {
            return switch (this) {
                case WALK -> 8f * (float) Math.sin(t * 0.7f);
                case SPRINT -> 12f * (float) Math.sin(t * 0.5f);
                case FLICK -> {
                    float cycle = t % 2.4f, turn = Math.clamp((cycle - 1.6f) / 0.16f, 0f, 1f);
                    yield ((float) Math.floor(t / 2.4f) + turn * turn * (3 - 2 * turn)) * 180f;
                }
                case STRAFE -> (float) Math.toDegrees(Math.atan2(-side(t), 7f));
                case ELYTRA -> 20f * (float) Math.sin(t * 0.4f);
            };
        }

        float forward(float t) {
            return switch (this) {
                case WALK -> 4.3f * t;
                case SPRINT -> 5.6f * t;
                case ELYTRA -> 25f * t;
                default -> 0f;
            };
        }

        float side(float t) { return this == STRAFE ? 3f * (float) Math.sin(t * 1.6f) : 0f; }

        /** The kind of movement, as the profile's amount for it (0 standing). */
        float moving(MotionBlur.Config c) {
            return switch (this) {
                case WALK, STRAFE -> c.walk;
                case SPRINT -> c.sprint;
                case ELYTRA -> c.fly;
                case FLICK -> 0f;
            };
        }
    }

    private final MotionBlur.Config c = MotionBlur.CONFIG;
    private Scenario scenario = Scenario.SPRINT;
    private float clock, timeScale = 1f, split = 0.5f;
    private int fps = 60;
    private boolean compare;

    public MotionLabScreen(Screen parent) {
        super(parent, "Motion Blur Lab", "Preview movement on a night run through the city", ACCENT);
    }

    @Override protected State snapshot() { return new State(c.enabled, MotionBlur.shareCode(c)); }

    @Override protected void restore(State state) {
        c.enabled = state.enabled();
        MotionBlur.Config back = MotionBlur.fromShareCode(state.profile());
        if (back != null) MotionBlur.adopt(back);
    }

    @Override protected void save() { MotionBlur.save(); }

    @Override protected boolean showFloor() { return false; }

    @Override protected boolean showSpin() { return false; }

    @Override protected String breadcrumb() { return "Modules / Motion Blur /"; }

    @Override protected float stageFraction() { return 0.6f; }

    // ------------------------------------------------------------------ controls

    /** Any hand edit turns the profile into a custom one. */
    private void custom() { c.preset = "Custom"; }

    private SliderControl slider(double min, double max, double step, DoubleSupplier get, Consumer<Float> set, String pattern, double scale) {
        return new SliderControl(min, max, step, get, v -> { set.accept((float) v); custom(); }, v -> String.format(Locale.ROOT, pattern, v * scale));
    }

    @Override protected void buildLayout(List<Object> layout) {
        layout.add(new Header("Motion blur"));
        layout.add(new Row("Motion blur", "Blur fast movement and camera turns in game.", new ToggleControl(() -> c.enabled, v -> c.enabled = v)));
        List<String> names = MotionBlur.PRESETS.stream().map(MotionBlur.Preset::name).toList();
        layout.add(new Row("Preset", "Start from a look, then shape it below.", new CycleControl<>(() -> withCustom(names), n -> n, () -> c.preset,
            n -> MotionBlur.PRESETS.stream().filter(p -> p.name().equals(n)).findFirst().ifPresent(p -> p.applyTo(c)))));
        layout.add(new Row("About", "What this preset is for.", new InfoControl(this::about)));
        layout.add(new Row("Engine", "Blend keeps fading copies of past frames; Streak smears along the turn; Hybrid does both.",
            new SegmentedControl<>(List.of(MotionBlur.Engine.values()), e -> e.label, () -> c.engine, e -> { c.engine = e; custom(); })));

        layout.add(new Header("Direction & look"));
        layout.add(new Row("Trail", "How long past frames linger (frame blend), in milliseconds of shutter.",
            new SliderControl(0, 2, 0.05, () -> c.strength, v -> { c.strength = (float) v; custom(); },
                v -> String.format(Locale.ROOT, "%.0f ms", MotionBlur.shutterSeconds((float) v) * 1000f)), () -> c.engine != MotionBlur.Engine.DIRECTIONAL));
        layout.add(new Row("Streak", "How long directional streaks are.", slider(0, 2, 0.05, () -> c.streak, v -> c.streak = v, "%.2f×", 1),
            () -> c.engine != MotionBlur.Engine.TEMPORAL));
        layout.add(new Row("Softness", "Shutter softness fades the ends of each streak. Lower values give a longer, more even exposure.",
            slider(0, 1, 0.05, () -> c.softness, v -> c.softness = v, "%.0f%%", 100), () -> c.engine != MotionBlur.Engine.TEMPORAL));
        layout.add(new Row("Edges", "Edge protection uses world depth to separate nearby objects from distant scenery. Visible in game.",
            slider(0, 1, 0.05, () -> c.edgeGuard, v -> c.edgeGuard = v, "%.0f%%", 100), () -> c.engine != MotionBlur.Engine.TEMPORAL));
        layout.add(new Row("Sideways", "How much turning left and right streaks.", slider(0, 1.5, 0.05, () -> c.horizontal, v -> c.horizontal = v, "%.0f%%", 100),
            () -> c.engine != MotionBlur.Engine.TEMPORAL));
        layout.add(new Row("Vertical", "How much looking up and down streaks.", slider(0, 1.5, 0.05, () -> c.vertical, v -> c.vertical = v, "%.0f%%", 100),
            () -> c.engine != MotionBlur.Engine.TEMPORAL));

        layout.add(new Header("Velocity response"));
        layout.add(new Row(null, "How much blur each camera speed gets: drag the points. Still on the left, a flick on the right.",
            new CurveControl(() -> c.curve, this::custom)));
        layout.add(new Row("Walking", "Blur from walking, even without turning.", slider(0, 1, 0.05, () -> c.walk, v -> c.walk = v, "%.0f%%", 100)));
        layout.add(new Row("Sprinting", "Blur from sprinting.", slider(0, 1, 0.05, () -> c.sprint, v -> c.sprint = v, "%.0f%%", 100)));
        layout.add(new Row("Flying", "Blur from elytra flight, growing with speed.", slider(0, 1, 0.05, () -> c.fly, v -> c.fly = v, "%.0f%%", 100)));
        layout.add(new Row("Combat clarity", "How much blur steps back while you fight (charging an attack or being hit).",
            slider(0, 1, 0.05, () -> c.combatClarity, v -> c.combatClarity = v, "%.0f%%", 100)));

        layout.add(new Header("Clarity zone"));
        layout.add(new Row("Sharp center", "Keep a circle round the crosshair sharp, for aiming.",
            slider(0, 0.45, 0.01, () -> c.clarityRadius, v -> c.clarityRadius = v, "%.0f%%", 100)));
        layout.add(new Row("Soft edge", "How gently the sharp center fades into the blur.",
            slider(0.02, 0.4, 0.01, () -> c.clarityFeather, v -> c.clarityFeather = v, "%.0f%%", 100), () -> c.clarityRadius > 0.005f));

        layout.add(new Header("Share"));
        layout.add(new Row("Copy profile", "Copy this profile as a short code to send to friends.", new ButtonControl("Copy code", true, () -> {
            minecraft.keyboardHandler.setClipboard(MotionBlur.shareCode(c));
            message("Copied a share code for " + c.preset);
        })));
        layout.add(new Row("Paste profile", "Use a profile code from the clipboard.", new ButtonControl("Paste code", false, () -> {
            MotionBlur.Config pasted = MotionBlur.fromShareCode(minecraft.keyboardHandler.getClipboard());
            if (pasted == null) { message("The clipboard has no motion blur code"); return; }
            MotionBlur.adopt(pasted);
            message("Loaded " + c.preset);
        })));
    }

    private static List<String> withCustom(List<String> names) {
        return MotionBlur.CONFIG.preset.equals("Custom") ? java.util.stream.Stream.concat(names.stream(), java.util.stream.Stream.of("Custom")).toList() : names;
    }

    private String about() {
        return MotionBlur.PRESETS.stream().filter(p -> p.name().equals(c.preset)).map(MotionBlur.Preset::about).findFirst().orElse("Your own profile");
    }

    @Override protected List<Chip> chips() {
        return List.of(
            new Chip(() -> scenario.label, 66, "The movement the studio plays; click for the next.",
                () -> scenario = Scenario.values()[(scenario.ordinal() + 1) % Scenario.values().length], false),
            new Chip(() -> Math.round(timeScale * 100) + "%", 40, "Slow motion: 100%, 50% or 25%.", () -> timeScale = timeScale > 0.75f ? 0.5f : timeScale > 0.375f ? 0.25f : 1f, false),
            new Chip(() -> fps + " fps", 46, "Simulated frame rate: the trail should look the same at each.",
                () -> fps = fps == 60 ? 144 : fps == 144 ? 30 : 60, false),
            new Chip(() -> compare ? "A/B: on" : "A/B: off", 50, "Split the view: sharp on the left, blurred on the right. Right-drag moves the divider.",
                () -> compare = !compare, false));
    }

    @Override protected String idleHint() {
        return compare ? "Right-drag to move the A/B divider · chips pick the scene, speed and frame rate" : "Chips pick the scene, speed and frame rate · Ctrl+Z undo";
    }

    @Override protected boolean stagePressed(double mx, double my) { return compare; }

    @Override protected void stageDragged(double dx, double dy, boolean shift) {
        split = Math.clamp(split + (float) dx / Math.max(1f, stage().w()), 0.05f, 0.95f);
    }

    // ------------------------------------------------------------------ the studio

    @Override protected void drawStage(UiContext ui, Stage st, float dt) {
        clock += dt * timeScale;
        GuiGraphicsExtractor g = ui.g();
        float frame = 1f / fps, t = clock;
        float turn = Math.abs(rate(t)), r = MotionBlur.response(c, turn, scenario.moving(c), false);
        int x0 = Math.round(st.x()), y0 = Math.round(st.y()), x1 = Math.round(st.x() + st.w()), y1 = Math.round(st.y() + st.h());
        int splitX = Math.round(st.x() + st.w() * split);
        NightCourse.skyline(g, st, scenario.yaw(t));
        // Blurred picture (right of the divider when comparing).
        g.enableScissor(compare ? splitX : x0, y0, x1, y1);
        drawBlurred(ui, st, t, frame, r);
        g.disableScissor();
        if (compare) {
            g.enableScissor(x0, y0, splitX, y1);
            drawScene(ui, st, t, 0f, 1f);
            g.disableScissor();
            Glass.rect(g, splitX - 1, st.y(), 2, st.h(), 0, ui.c(0xC0FFFFFF));
            ui.text("Sharp", st.x() + 8, st.y() + 8, UiContext.TEXT);
            ui.text("Blurred", splitX + 8, st.y() + 8, UiContext.TEXT);
        }
        // The sharp zone, kept clear and outlined like a lens.
        if (c.clarityRadius > 0.005f && c.enabled) {
            float radius = c.clarityRadius * st.h(), cx = st.x() + st.w() / 2, cy = st.y() + st.h() / 2;
            int sx0 = Math.round(Math.max(compare ? splitX : x0, cx - radius)), sy0 = Math.round(cy - radius);
            if (sx0 < cx + radius) {
                g.enableScissor(sx0, sy0, Math.round(cx + radius), Math.round(cy + radius));
                NightCourse.skyline(g, st, scenario.yaw(t));
                drawScene(ui, st, t, 0f, 1f);
                g.disableScissor();
            }
            Glass.image(g, Glass.RING, cx - radius, cy - radius, radius * 2, radius * 2, ui.c(Glass.withAlpha(ACCENT, 0xB0)));
        }
        Glass.rect(g, st.x() + st.w() / 2 - 4, st.y() + st.h() / 2, 9, 1, 0, ui.c(0xE0FFFFFF));
        Glass.rect(g, st.x() + st.w() / 2, st.y() + st.h() / 2 - 4, 1, 9, 0, ui.c(0xE0FFFFFF));
        float fade = (float) (-MotionBlur.shutterSeconds(c.strength) * r * Math.log(0.1)) * 1000f;
        String info = !c.enabled ? "Motion blur is off in game"
            : String.format(Locale.ROOT, "%s · turning %.0f°/s · blur %.0f%%%s", scenario.label, turn, r * 100,
                c.engine == MotionBlur.Engine.DIRECTIONAL ? "" : String.format(Locale.ROOT, " · trail fades in %.0f ms", fade));
        Glass.rect(g, st.x() + 6, st.y() + st.h() - 18, Math.min(st.w() - 12, font.width(info) + 10), 13, 6, ui.c(0xA0000000));
        ui.text(ui.fit(info, st.w() - 22), st.x() + 11, st.y() + st.h() - 15, UiContext.TEXT_DIM);
    }

    /** Turn speed in degrees per second at t, from the scenario itself. */
    private float rate(float t) { return (scenario.yaw(t + 0.005f) - scenario.yaw(t - 0.005f)) / 0.01f; }

    /** Project the light markers at successive shutter times. The distant sky stays fixed during an exposure. */
    private void drawBlurred(UiContext ui, Stage st, float t, float frame, float r) {
        if (!c.enabled || r <= 0.001f) { drawScene(ui, st, t, 0f, 1f); return; }
        float keep = MotionBlur.keep(c, r, frame);
        if (keep > 0.01f) {
            int trail = Math.min(MAX_TRAIL, (int) Math.ceil(Math.log(0.04) / Math.log(keep)));
            for (int k = trail; k >= 1; k--) drawScene(ui, st, t - k * frame, 0f, (float) Math.pow(keep, k) * 0.75f);
        }
        float[] s = MotionBlur.streak(c, r, rate(t), 0f, FOV, st.w() / Math.max(1f, st.h()));
        float spread = s[0] * FOV * st.w() / Math.max(1f, st.h());
        float duration = c.engine == MotionBlur.Engine.TEMPORAL ? 0f : 0.022f * c.streak * r;
        boolean streak = Math.abs(spread) > 0.05f || duration > 0.002f && scenario.moving(c) > 0f;
        if (streak) {
            for (int i = 4; i > 0; i--) {
                float f = i / 4.5f;
                float weight = 0.31f * (1f - c.softness * f * f * (3 - 2 * f));
                float shift = duration * f * 0.5f;
                drawScene(ui, st, t + shift, scenario.yaw(t) - scenario.yaw(t + shift) + spread * f * 0.5f, weight);
                drawScene(ui, st, t - shift, scenario.yaw(t) - scenario.yaw(t - shift) - spread * f * 0.5f, weight);
            }
        }
        drawScene(ui, st, t, 0f, keep > 0.01f ? 1f - keep * 0.25f : streak ? 0.72f : 1f);
    }

    private void drawScene(UiContext ui, Stage st, float t, float extraYaw, float alpha) {
        float yaw = (float) Math.toRadians(scenario.yaw(t) + extraYaw);
        float eye = EYE + (scenario == Scenario.ELYTRA ? 6f : 0f);
        float focal = st.h() / (2f * (float) Math.tan(Math.toRadians(FOV / 2)));
        NightCourse.track(ui.g(), st, yaw, scenario.side(t), scenario.forward(t), eye, focal,
            scenario == Scenario.STRAFE || scenario == Scenario.FLICK, alpha);
    }
}
