package dev.felle.visuals.uilab.hud;

import dev.felle.visuals.ui.Glass;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.ColorWheelControl;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.control.UiContext;
import dev.felle.visuals.ui.lab.LabShell;
import dev.felle.visuals.uilab.GlassUi;
import dev.felle.visuals.uilab.UiSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.screens.Screen;

/**
 * Every setting of one widget's look, or of the whole HUD's theme, with the widgets painted live on the stage by the
 * same code that draws them in game. A widget follows the HUD theme until it is given a look of its own.
 */
public final class HudStyleScreen extends LabShell<String> {
    /** Index of the widget being edited, or -1 for the HUD theme. An index survives undo, a reference would not. */
    private final int index;
    private final List<HudWidgetView> preview = new ArrayList<>();

    public HudStyleScreen(Screen parent, int index) {
        super(parent, index < 0 ? "HUD theme" : "Widget settings",
                index < 0 ? "The look every widget follows unless it has its own" : "This widget's look and layout · live on the right", 0x8AB4FF);
        this.index = index;
    }

    @Override protected void init() {
        super.init();
        HudRuntime.preparePreview(minecraft);
    }

    private HudProfile hud() { return HudRuntime.profile(); }

    private HudProfile.Widget widget() {
        List<HudProfile.Widget> widgets = hud().widgets;
        return index >= 0 && index < widgets.size() ? widgets.get(index) : null;
    }

    /** The look the controls edit: the HUD theme, or the widget's (its own, else a read of the theme). */
    private HudProfile.Theme look() {
        HudProfile.Widget widget = widget();
        return widget == null ? hud().theme : hud().look(widget);
    }

    private boolean editable() { return widget() == null || widget().style != null; }

    @Override protected void save() {
        HudRuntime.save();
        for (HudWidgetView view : HudRuntime.views()) view.invalidate();
    }

    @Override protected String snapshot() { return hud().toJson(); }

    @Override protected void restore(String state) {
        HudProfile old = HudProfile.fromJson(state);
        if (old != null) HudRuntime.use(old);
        preview.clear();
    }

    @Override protected boolean showFloor() { return false; }

    @Override protected float stageFraction() { return 0.45f; }

    @Override protected String idleHint() { return "Changes apply live · Ctrl+Z undo · Esc back to the editor"; }

    // ------------------------------------------------------------------ rows

    private static String pct(double v) { return Math.round(v * 100) + "%"; }

    private static String px(double v) { return String.format(Locale.ROOT, "%.0f px", v); }

    private static Row slider(String label, String hint, double min, double max, double step, DoubleSupplier get,
                              java.util.function.DoubleConsumer set, java.util.function.DoubleFunction<String> format, BooleanSupplier when) {
        return new Row(label, hint, new SliderControl(min, max, step, get, set, format), when);
    }

    private static Row toggle(String label, String hint, BooleanSupplier get, java.util.function.Consumer<Boolean> set, BooleanSupplier when) {
        return new Row(label, hint, new ToggleControl(get, set), when);
    }

    private static Row colour(String label, String hint, java.util.function.IntSupplier get, java.util.function.IntConsumer set, BooleanSupplier when) {
        return new Row(label, hint, new ColorWheelControl(get, set), when);
    }

    private static <T> Row choice(String label, String hint, T[] values, java.util.function.Function<T, String> name,
                                  Supplier<T> get, java.util.function.Consumer<T> set, BooleanSupplier when) {
        return new Row(label, hint, new SegmentedControl<>(List.of(values), name, get, set), when);
    }

    /** The look a control writes to. For a widget the first change gives it a look of its own. */
    private HudProfile.Theme edit() {
        HudProfile.Widget widget = widget();
        return widget == null ? hud().theme : widget.ownStyle(hud().theme);
    }

    @Override protected void buildLayout(List<Object> layout) {
        HudProfile.Widget widget = widget();
        BooleanSupplier on = () -> true;
        BooleanSupplier glass = () -> look().surface == HudProfile.Surface.GLASS;
        BooleanSupplier vanilla = () -> look().surface == HudProfile.Surface.VANILLA;
        BooleanSupplier panel = () -> look().surface != HudProfile.Surface.NONE;
        if (widget != null) widgetRows(layout, widget);

        layout.add(new Header("Look"));
        if (widget != null) {
            layout.add(toggle("Own look", "On as soon as you change anything below. Off goes back to following the HUD theme.",
                    () -> widget.style != null, v -> {
                        if (v) widget.ownStyle(hud().theme); else widget.followHud();
                    }, on));
        }
        layout.add(new Row("Start from", "Choose a style and tune it below.", new CycleControl<>(HudProfile.THEMES, n -> n,
                () -> look().name, this::applyTheme)));
        layout.add(new Row("Match the interface", "Takes the colours, corners and font of your interface style.",
                new ButtonControl("Copy it", false, this::copyInterface)));

        layout.add(new Header("Panel"));
        layout.add(choice("Made of", "Glass, Minecraft's own panel texture, or nothing.", HudProfile.Surface.values(), v -> v.label,
                () -> look().surface, v -> edit().surface = v, on));
        layout.add(colour("Colour", "The panel's colour.", () -> look().background, v -> edit().background = v, glass));
        layout.add(colour("Texture tint", "Multiplies Minecraft's texture. White leaves it as it is.", () -> look().vanillaTint,
                v -> edit().vanillaTint = v, vanilla));
        layout.add(slider("Opacity", "How solid the panel is.", 0, 1, 0.05, () -> look().opacity, v -> edit().opacity = (float) v, HudStyleScreen::pct, panel));
        layout.add(slider("Corners", "How round the corners are.", 0, 10, 0.5, () -> look().radius, v -> edit().radius = (float) v, HudStyleScreen::px, glass));
        layout.add(slider("Gradient", "How much the panel darkens towards the bottom.", 0, 1, 0.05, () -> look().gradient,
                v -> edit().gradient = (float) v, HudStyleScreen::pct, glass));
        layout.add(slider("Glass sheen", "How much accent light catches on the glass.", 0, 1, 0.05, () -> look().sheen,
                v -> edit().sheen = (float) v, HudStyleScreen::pct, glass));
        layout.add(toggle("Outline", "A hairline edge.", () -> look().outline, v -> edit().outline = v, glass));
        layout.add(slider("Outline strength", "How clearly the edge shows.", 0, 1, 0.05, () -> look().outlineStrength,
                v -> edit().outlineStrength = (float) v, HudStyleScreen::pct, () -> glass.getAsBoolean() && look().outline));
        layout.add(colour("Outline colour", "The edge's colour.", () -> look().outlineColor, v -> edit().outlineColor = v,
                () -> glass.getAsBoolean() && look().outline));
        layout.add(toggle("Edge glow", "The top edge catches the accent colour.", () -> look().edgeGlow, v -> edit().edgeGlow = v,
                () -> glass.getAsBoolean() && look().outline));
        layout.add(slider("Shadow", "A soft shadow under the panel.", 0, 1, 0.05, () -> look().panelShadow,
                v -> edit().panelShadow = (float) v, HudStyleScreen::pct, panel));
        layout.add(slider("Padding", "Space between the panel's edge and what is in it.", 0, 12, 1, () -> look().padding,
                v -> edit().padding = (float) v, HudStyleScreen::px, on));

        layout.add(new Header("Text and colour"));
        layout.add(colour("Text colour", "The main text.", () -> look().text, v -> edit().text = v, () -> !look().rainbowText));
        layout.add(toggle("Rainbow text", "The text cycles through the colours.", () -> look().rainbowText, v -> edit().rainbowText = v, on));
        layout.add(colour("Accent colour", "Highlights: pressed keys, compass marks, effect times.", () -> look().accent, v -> edit().accent = v,
                () -> !look().rainbowAccent));
        layout.add(toggle("Rainbow accent", "The accent cycles through the colours.", () -> look().rainbowAccent, v -> edit().rainbowAccent = v, on));
        layout.add(toggle("Own secondary colour", "Off uses the accent for effect times and the like.", () -> look().labelColor >= 0,
                v -> edit().labelColor = v ? look().accent : -1, on));
        layout.add(colour("Secondary colour", "Effect times and similar.", () -> Math.max(0, look().labelColor), v -> edit().labelColor = v,
                () -> look().labelColor >= 0));
        layout.add(choice("Font", "Interface uses whatever the interface is set to.", HudProfile.Typeface.values(), v -> v.label,
                () -> look().font, v -> edit().font = v, on));
        layout.add(toggle("Text shadow", "A drop shadow behind the text.", () -> look().shadow, v -> edit().shadow = v, on));
    }

    /** What belongs to the widget itself rather than to a look. */
    private void widgetRows(List<Object> layout, HudProfile.Widget w) {
        BooleanSupplier always = () -> true;
        HudProfile.Type type = w.type;
        layout.add(new Header(w.name));
        layout.add(slider("Size", "The whole widget.", 0.5, 3, 0.05, () -> w.scale, v -> w.scale = (float) v, HudStyleScreen::pct, always));
        layout.add(toggle("Panel behind it", "Off shows only the content.", () -> w.background, v -> w.background = v,
                () -> type != HudProfile.Type.KEYSTROKES));
        layout.add(new Row("Show", "When the widget is on screen.", new CycleControl<>(List.of(HudProfile.Rule.values()), v -> v.label,
                () -> w.rule, v -> w.rule = v), always));
        layout.add(toggle("Own text colour", "Overrides the look's text colour.", () -> w.color >= 0, v -> w.color = v ? 0xFFFFFF : -1, always));
        layout.add(colour("Widget text colour", "This widget's text.", () -> Math.max(0, w.color), v -> w.color = v, () -> w.color >= 0));
        if (type == HudProfile.Type.TEXT || type == HudProfile.Type.ALERTS || type == HudProfile.Type.TARGET || type == HudProfile.Type.INVENTORY
                || type == HudProfile.Type.SCOREBOARD) {
            layout.add(choice("Align", "Where lines sit across the widget.", HudProfile.Align.values(), v -> v.label, () -> w.align, v -> w.align = v, always));
        }
        if (type == HudProfile.Type.ITEMS || type == HudProfile.Type.ARMOR || type == HudProfile.Type.EFFECTS) {
            layout.add(choice("Direction", "Which way the list runs.", HudProfile.Flow.values(), v -> v.label, () -> w.flow, v -> w.flow = v, always));
        }
        if (type == HudProfile.Type.ITEMS || type == HudProfile.Type.ARMOR || type == HudProfile.Type.EFFECTS
                || type == HudProfile.Type.INVENTORY || type == HudProfile.Type.KEYSTROKES) {
            layout.add(slider("Spacing", "Gap between entries.", 0, 20, 1, () -> w.spacing, v -> w.spacing = (int) Math.round(v), HudStyleScreen::px, always));
        }
        switch (type) {
            case ITEMS -> layout.add(toggle("Counts", "How many you carry.", () -> w.labels, v -> w.labels = v, always));
            case ARMOR -> layout.add(toggle("Durability", "The percentage left.", () -> w.labels, v -> w.labels = v, always));
            case EFFECTS -> {
                layout.add(toggle("Names and times", "Off shows the icons alone.", () -> w.labels, v -> w.labels = v, always));
                layout.add(toggle("Replace Minecraft's icons", "Hides the icons in the corner while this widget shows.",
                        () -> w.replaceVanilla, v -> w.replaceVanilla = v, always));
            }
            case KEYSTROKES -> {
                layout.add(toggle("Mouse buttons", "Left and right button.", () -> w.mouseKeys, v -> w.mouseKeys = v, always));
                layout.add(toggle("Clicks per second", "Shown on the mouse buttons while clicking.", () -> w.cps, v -> w.cps = v, () -> w.mouseKeys));
                layout.add(toggle("Space bar", "The jump key.", () -> w.spaceBar, v -> w.spaceBar = v, always));
                layout.add(toggle("Sneak and sprint", "Two more keys under the others.", () -> w.sneakSprint, v -> w.sneakSprint = v, always));
            }
            case COMPASS -> layout.add(slider("Width", "How long the ribbon is.", 80, 320, 4, () -> w.length,
                    v -> w.length = (int) Math.round(v), HudStyleScreen::px, always));
            case PACE -> layout.add(toggle("History", "The last four seconds of horizontal speed.", () -> w.labels, v -> w.labels = v, always));
            case WEATHER -> layout.add(toggle("Wind dial", "The arrow points downwind relative to your view.", () -> w.labels, v -> w.labels = v, always));
            case TARGET -> layout.add(toggle("Health bar", "A bar between the name and the numbers.", () -> w.healthBar, v -> w.healthBar = v, always));
            case ALERTS -> {
                layout.add(colour("Warning colour", "The colour warnings flash in.", () -> w.alertColor, v -> w.alertColor = v, always));
                layout.add(toggle("Pulse", "Warnings gently pulse.", () -> w.pulse, v -> w.pulse = v, always));
                layout.add(slider("Armour below", "Warn when a piece falls under this.", 1, 90, 1, () -> w.threshold,
                        v -> w.threshold = (int) Math.round(v), v -> Math.round(v) + "%", always));
                layout.add(slider("Health at or below", "Health points, absorption included. 0 turns it off.", 0, 20, 1, () -> w.healthThreshold,
                        v -> w.healthThreshold = (int) Math.round(v), v -> Math.round(v) == 0 ? "Off" : Math.round(v) + " HP", always));
                layout.add(slider("Totems at or below", "0 turns the totem warning off.", 0, 10, 1, () -> w.totemThreshold,
                        v -> w.totemThreshold = (int) Math.round(v), v -> Math.round(v) == 0 ? "Off" : Long.toString(Math.round(v)), always));
            }
            case INVENTORY -> layout.add(toggle("Free slot count", "A line under the grid.", () -> w.labels, v -> w.labels = v, always));
            case SCOREBOARD -> {
                layout.add(toggle("Scores", "The numbers on the right.", () -> w.labels, v -> w.labels = v, always));
                layout.add(toggle("Replace Minecraft's sidebar", "Hides the vanilla scoreboard while this widget shows.",
                        () -> w.replaceVanilla, v -> w.replaceVanilla = v, always));
            }
            case TEXT -> { }
        }
    }

    private void applyTheme(String name) {
        replaceLook(HudProfile.theme(name));
    }

    private void replaceLook(HudProfile.Theme next) {
        HudProfile.Widget widget = widget();
        if (widget == null) hud().theme = next; else widget.style = next;
    }

    /** The interface style's colours, corners and font as a HUD look. */
    private void copyInterface() {
        UiSettings ui = GlassUi.settings();
        HudProfile.Theme next = look().copy();
        next.name = "Interface";
        next.surface = ui.surface == UiSettings.Surface.VANILLA ? HudProfile.Surface.VANILLA : HudProfile.Surface.GLASS;
        next.background = ui.glassColor();
        next.vanillaTint = ui.vanillaTint;
        next.opacity = ui.opacity;
        next.radius = ui.roundness;
        next.accent = ui.accent;
        next.rainbowAccent = ui.rainbowAccent;
        next.outlineStrength = ui.outlineStrength;
        next.outline = ui.outlineStrength > 0;
        next.panelShadow = ui.shadowStrength * 0.6f;
        next.edgeGlow = ui.edgeGlow;
        next.sheen = ui.sheen;
        next.shadow = ui.fontShadow;
        next.font = switch (ui.font) {
            case INTER -> HudProfile.Typeface.INTER;
            case NUNITO -> HudProfile.Typeface.NUNITO;
            case MINECRAFT -> HudProfile.Typeface.INTERFACE;
        };
        replaceLook(next);
    }

    // ------------------------------------------------------------------ stage

    @Override protected void drawStage(UiContext ui, Stage st, float dt) {
        var g = ui.g();
        Glass.gradient(g, st.x(), st.y(), st.w(), st.h(), 12, ui.c(0xFF5D86B8), ui.c(0xFF2E4A3A));
        HudProfile.Widget only = widget();
        List<HudProfile.Widget> shown = only != null ? List.of(only) : samples();
        if (preview.size() != shown.size() || (only != null && preview.get(0).widget != only)) {
            preview.clear();
            for (HudProfile.Widget widget : shown) preview.add(new HudWidgetView(widget));
        }
        float y = st.y() + 14;
        if (only != null) y = st.y() + st.h() / 2;
        g.enableScissor(Math.round(st.x()), Math.round(st.y()), Math.round(st.x() + st.w()), Math.round(st.y() + st.h()));
        for (HudWidgetView view : preview) {
            HudProfile.Theme theme = hud().look(view.widget);
            view.invalidate();
            view.refresh(minecraft, HudData.INSTANCE, true, theme);
            float scale = Math.min(only != null ? 2.5f : 1.2f,
                    Math.min((st.w() - 24) / view.width, (st.h() - 24) / view.height)) * (only != null ? Math.min(1f, view.widget.scale) : 1f);
            float x = st.x() + (st.w() - view.width * scale) / 2;
            float top = only != null ? y - view.height * scale / 2 : y;
            g.pose().pushMatrix();
            g.pose().translate(Math.round(x), Math.round(top));
            g.pose().scale(scale, scale);
            view.paint(g, theme, minecraft);
            g.pose().popMatrix();
            y += view.height * scale + 8;
        }
        g.disableScissor();
    }

    private List<HudProfile.Widget> samples;

    /** What the theme screen paints: a text, keys and a target card. */
    private List<HudProfile.Widget> samples() {
        if (samples == null) {
            samples = List.of(HudProfile.text("Sample", "{fps} FPS · {ping} ms\\n{x} {y} {z}", HudLayout.Anchor.TOP_LEFT, 0, 0),
                    new HudProfile.Widget(HudProfile.Type.KEYSTROKES, "Keys", HudLayout.Anchor.TOP_LEFT, 0, 0),
                    new HudProfile.Widget(HudProfile.Type.TARGET, "Target", HudLayout.Anchor.TOP_LEFT, 0, 0));
        }
        return samples;
    }
}
