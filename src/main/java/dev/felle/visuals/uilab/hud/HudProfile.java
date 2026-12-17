package dev.felle.visuals.uilab.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One shareable HUD: its widgets, their look and the vanilla-HUD switches. Saved as JSON, shared as a short
 * "FVHUD1:" string through the clipboard or as the file itself. Everything read from outside is clamped by
 * {@link #normalize()}.
 */
public final class HudProfile {
    public enum Type { TEXT, KEYSTROKES, ITEMS, ARMOR, EFFECTS, COMPASS, TARGET, ALERTS, INVENTORY, SCOREBOARD, PACE, WEATHER }

    /** What a widget's panel is made of. */
    public enum Surface {
        GLASS("Glass"), VANILLA("Vanilla"), NONE("None");
        public final String label;
        Surface(String label) { this.label = label; }
    }

    /** A widget's typeface; {@code INTERFACE} uses whatever the interface is set to. */
    public enum Typeface {
        INTERFACE("Interface", null), MINECRAFT("Minecraft", "fellesvisuals:ui_minecraft"),
        INTER("Inter", "fellesvisuals:ui_inter"), NUNITO("Nunito", "fellesvisuals:ui_nunito");
        public final String label, id;
        Typeface(String label, String id) { this.label = label; this.id = id; }
    }

    public enum Align {
        LEFT("Left"), CENTER("Centre"), RIGHT("Right");
        public final String label;
        Align(String label) { this.label = label; }
    }

    public enum Flow {
        AUTO("Usual"), ROW("Across"), COLUMN("Down");
        public final String label;
        Flow(String label) { this.label = label; }
    }

    /** When a widget shows. */
    public enum Rule {
        ALWAYS("Always"), IN_COMBAT("In combat"), OUT_OF_COMBAT("Out of combat"), SNEAKING("While sneaking");
        public final String label;
        Rule(String label) { this.label = label; }
    }

    public static final class Widget {
        public Type type = Type.TEXT;
        public String name = "Text";
        public HudLayout.Anchor anchor = HudLayout.Anchor.TOP_LEFT;
        public float x = 4, y = 4, scale = 1;
        public boolean visible = true, locked = false, background = true;
        public Rule rule = Rule.ALWAYS;
        /** Text colour, or -1 for the theme's. */
        public int color = -1;
        /** The format of a text widget; see {@link HudTemplate}. */
        public String text = "";
        /** Item ids an item counter shows. */
        public List<String> items = new ArrayList<>();
        /** Alerts: warn when armour durability falls below this percentage. */
        public int threshold = 15;
        /** This widget's own look, or null to follow the HUD theme. */
        public Theme style;
        public Align align = Align.LEFT;
        /** Which way item, armour and effect lists run; AUTO is each kind's usual way. */
        public Flow flow = Flow.AUTO;
        /** Gap between entries, in GUI pixels. */
        public int spacing = 2;
        /** Counts, durability, effect names and times. */
        public boolean labels = true;
        /** Keystrokes: which rows besides WASD. */
        public boolean mouseKeys = true, spaceBar = true, cps = true, sneakSprint = false;
        /** Compass: its width in GUI pixels. */
        public int length = 168;
        public boolean healthBar = true;
        /** Alerts: colour, pulsing, and the health (points) and totem count that raise a warning. */
        public int alertColor = 0xFF5555, healthThreshold = 8, totemThreshold = 1;
        public boolean pulse = true;
        /** Effects and scoreboard: hide Minecraft's own while this widget shows. */
        public boolean replaceVanilla = true;

        public Widget() {}

        public Widget(Type type, String name, HudLayout.Anchor anchor, float x, float y) {
            this.type = type;
            this.name = name;
            this.anchor = anchor;
            this.x = x;
            this.y = y;
        }

        /** Gives the widget a look of its own, starting from what it shows now. */
        public Theme ownStyle(Theme hud) {
            if (style == null) style = hud.copy();
            return style;
        }

        public void followHud() { style = null; }

        public Widget copy() {
            Widget w = GSON.fromJson(GSON.toJson(this), Widget.class);
            return w;
        }
    }

    public static final class Theme {
        public String name = "Glass";
        public Surface surface = Surface.GLASS;
        public int background = 0x101216;
        public float opacity = 0.55f, radius = 4;
        /** {@code shadow} is the shadow behind text. */
        public boolean outline = true, shadow = true;
        public int outlineColor = 0xFFFFFF;
        public float outlineStrength = 1f;
        /** Soft shadow under the panel, and how much the panel darkens towards its bottom. */
        public float panelShadow = 0f, gradient = 0f, sheen = 0f;
        public boolean edgeGlow = false;
        public int text = 0xFFFFFF, accent = 0x8AB4FF;
        /** Secondary text such as effect times; -1 follows the accent. */
        public int labelColor = -1;
        public boolean rainbowAccent = false, rainbowText = false;
        public Typeface font = Typeface.INTERFACE;
        /** Vanilla surface: the colour Minecraft's panel texture is multiplied by. */
        public int vanillaTint = 0xFFFFFF;
        public float padding = 3;

        public Theme copy() { return GSON.fromJson(GSON.toJson(this), Theme.class); }

        void normalize() {
            if (name == null) name = "Custom";
            if (surface == null) surface = Surface.GLASS;
            if (font == null) font = Typeface.INTERFACE;
            background &= 0xFFFFFF; text &= 0xFFFFFF; accent &= 0xFFFFFF; outlineColor &= 0xFFFFFF; vanillaTint &= 0xFFFFFF;
            if (labelColor != -1) labelColor &= 0xFFFFFF;
            opacity = bound(opacity, 0, 1, 0.55f);
            radius = bound(radius, 0, 10, 4);
            outlineStrength = bound(outlineStrength, 0, 1, 1);
            panelShadow = bound(panelShadow, 0, 1, 0);
            gradient = bound(gradient, 0, 1, 0);
            sheen = bound(sheen, 0, 1, 0);
            padding = bound(padding, 0, 12, 3);
        }
    }

    /** Starting looks match the interface ("Glass" is its Dark). */
    public static final List<String> THEMES = List.of("Vanilla", "Vanilla Clear", "Vanilla Dark", "Glass", "Light",
            "Clear", "Midnight", "Neon", "Mono", "Sakura", "Borealis", "Kintsugi");
    public static final int MAX_WIDGETS = 48;
    private static final int MAX_SHARE = 96 * 1024;
    private static final String SHARE_PREFIX = "FVHUD1:";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public List<Widget> widgets = new ArrayList<>();
    public Theme theme = new Theme();
    public boolean enabled = true;
    public boolean snap = true;
    /** Vanilla HUD switches. All off: nothing of Minecraft's changes. */
    public boolean effectTimers = false, hideVanillaEffects = false, hideScoreboard = false, hideBossBars = false;
    public boolean crosshairHighlight = false;
    public int crosshairColor = 0xFF3B30;
    /** A drawn crosshair in place of vanilla's sprite; vanilla's attack indicator and rules stay. */
    public CrosshairStyle crosshairStyle = CrosshairStyle.VANILLA;
    public int crosshairShapeColor = 0xFFFFFF, crosshairSize = 4, crosshairGap = 2, crosshairThickness = 1;
    public boolean crosshairOutline = true;
    /** Opacity of the drawn crosshair, 10..100 %, and the outline's colour, opacity (0..100 %) and width (1..3). */
    public int crosshairOpacity = 100, crosshairOutlineColor = 0x000000, crosshairOutlineOpacity = 75, crosshairOutlineWidth = 1;
    /** A dot in the middle of the cross, ring and square shapes. */
    public boolean crosshairDot = false;
    /** Drawn in screen pixels instead of GUI pixels (razor thin at any GUI scale), turned 45° for bridging. */
    public boolean crosshairCrisp = false, crosshairRotate45 = false;
    /** Minecraft's own trick: the crosshair inverts what is behind it, so it reads on any background. */
    public boolean crosshairInvert = false;
    /** The picture used by the Image crosshair, and its size in GUI pixels (8..64). */
    public String crosshairImage = "";
    public int crosshairImageSize = 15;
    /** Replaces Minecraft's attack indicator under the crosshair; VANILLA keeps Minecraft's own. */
    public AttackIndicatorStyle attackIndicator = AttackIndicatorStyle.VANILLA;
    public int attackIndicatorColor = 0xFFFFFF, attackIndicatorReadyColor = 0x6CE1C6;
    /** Brightness of the image indicator while it charges, 0..100 %; full brightness once charged. */
    public int attackIndicatorDim = 35;
    /** Size (50..300 %) and distance below the crosshair (-24..40 GUI pixels; 9 is Minecraft's). */
    public int attackIndicatorScale = 100, attackIndicatorOffset = 9;
    public String attackIndicatorImage = "";
    /** The image lights up from the bottom as it charges; off dims the whole image until it is ready. */
    public boolean attackIndicatorFill = true;
    /** Stays visible (at full brightness) once charged; off hides it like Minecraft unless you aim at a mob. */
    public boolean attackIndicatorShowReady = true;

    public enum AttackIndicatorStyle {
        VANILLA("Minecraft's"), CLASSIC("Classic HD"), BAR("Sleek bar"), RING("Ring"), CROSSHAIR("Crosshair fills"), IMAGE("Image");

        public final String label;

        AttackIndicatorStyle(String label) { this.label = label; }
    }
    /** Combat additions, all off until chosen. */
    public boolean targetBrackets = false, hitMarkers = false, tntTimers = false, teamMarkers = false;
    public int hitMarkerColor = 0xFFFFFF;
    /** Dragged widgets also land on a grid of this many pixels when no edge catches them; 0 for none. */
    public int gridSize = 0;

    public enum CrosshairStyle {
        VANILLA("Vanilla"), DOT("Dot"), CROSS("Cross"), CIRCLE("Circle"), CROSS_DOT("Cross + dot"),
        X("X"), T("T"), SQUARE("Square"), CHEVRON("Arrow"), IMAGE("Image");

        public final String label;

        CrosshairStyle(String label) { this.label = label; }
    }

    public static Theme theme(String name) {
        Theme t = new Theme();
        t.name = name;
        switch (name) {
            case "Vanilla" -> { t.surface = Surface.VANILLA; t.opacity = 1; t.text = 0x3F3F3F; t.shadow = false; t.accent = 0x3366CC; t.padding = 5; }
            case "Vanilla Clear" -> { t.surface = Surface.VANILLA; t.opacity = 0.45f; t.accent = 0xFFFFFF; t.padding = 5; }
            case "Vanilla Dark" -> { t.surface = Surface.VANILLA; t.opacity = 1; t.vanillaTint = 0x5C5C60; t.accent = 0xFFD75F; t.padding = 5; }
            case "Light" -> { t.background = 0xE8ECF4; t.opacity = 0.7f; t.radius = 5; t.text = 0x15181E; t.accent = 0x3366CC; t.shadow = false; }
            case "Clear" -> { t.opacity = 0; t.outline = false; }
            case "Midnight" -> { t.background = 0x0B1430; t.opacity = 0.72f; t.radius = 7; t.accent = 0x7AA2FF; t.panelShadow = 0.5f; }
            case "Neon" -> { t.background = 0x07040F; t.opacity = 0.65f; t.radius = 2; t.text = 0x7CFFEA; t.accent = 0xFF3DCB; t.edgeGlow = true; }
            case "Mono" -> { t.background = 0x000000; t.opacity = 0.45f; t.radius = 0; t.outline = false; t.accent = 0xFFFFFF; }
            case "Sakura" -> { t.background = 0x43202F; t.opacity = 0.68f; t.radius = 8; t.text = 0xFFEAF2; t.accent = 0xFF9CC6; t.edgeGlow = true; }
            case "Borealis", "Kintsugi" -> {
                boolean cold = name.equals("Borealis");
                t.background = cold ? 0x071429 : 0x1B141C;
                t.text = cold ? 0xEBFCFF : 0xFFF4E1;
                t.accent = cold ? 0x68F5DB : 0xFFC576;
                t.outlineColor = t.accent;
                t.opacity = 0.85f; t.radius = cold ? 6 : 3; t.edgeGlow = cold;
                t.padding = 5; t.sheen = cold ? 0.91f : 0.68f; t.gradient = 0.24f;
                t.shadow = false; t.panelShadow = 0.48f; t.font = Typeface.INTER;
            }
            default -> t.name = "Glass";
        }
        return t;
    }

    /** The look a widget is drawn with: its own, or the HUD theme. */
    public Theme look(Widget widget) { return widget.style != null ? widget.style : theme; }

    /** Clamps everything to sane values; widgets of an unknown kind are dropped. */
    public HudProfile normalize() {
        if (widgets == null) widgets = new ArrayList<>();
        widgets.removeIf(w -> w == null || w.type == null);
        while (widgets.size() > MAX_WIDGETS) widgets.removeLast();
        for (Widget w : widgets) {
            if (w.name == null) w.name = "Widget";
            if (w.name.length() > 32) w.name = w.name.substring(0, 32);
            if (w.anchor == null) w.anchor = HudLayout.Anchor.TOP_LEFT;
            if (w.rule == null) w.rule = Rule.ALWAYS;
            w.x = bound(w.x, -4096, 4096, 4);
            w.y = bound(w.y, -4096, 4096, 4);
            w.scale = bound(w.scale, 0.5f, 3, 1);
            if (w.color != -1) w.color &= 0xFFFFFF;
            if (w.style != null) w.style.normalize();
            if (w.align == null) w.align = Align.LEFT;
            if (w.flow == null) w.flow = Flow.AUTO;
            w.spacing = Math.clamp(w.spacing, 0, 20);
            w.length = Math.clamp(w.length, 80, 320);
            w.alertColor &= 0xFFFFFF;
            w.healthThreshold = Math.clamp(w.healthThreshold, 0, 20);
            w.totemThreshold = Math.clamp(w.totemThreshold, 0, 10);
            if (w.text == null) w.text = "";
            if (w.text.length() > 512) w.text = w.text.substring(0, 512);
            if (w.items == null) w.items = new ArrayList<>();
            w.items.removeIf(id -> id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            while (w.items.size() > 12) w.items.removeLast();
            w.threshold = Math.clamp(w.threshold, 1, 90);
        }
        if (theme == null) theme = new Theme();
        theme.normalize();
        crosshairColor &= 0xFFFFFF;
        if (crosshairStyle == null) crosshairStyle = CrosshairStyle.VANILLA;
        crosshairShapeColor &= 0xFFFFFF;
        hitMarkerColor &= 0xFFFFFF;
        crosshairSize = Math.clamp(crosshairSize, 1, 15);
        crosshairGap = Math.clamp(crosshairGap, 0, 10);
        crosshairThickness = Math.clamp(crosshairThickness, 1, 5);
        gridSize = Math.clamp(gridSize, 0, 32);
        crosshairOpacity = Math.clamp(crosshairOpacity, 10, 100);
        crosshairOutlineColor &= 0xFFFFFF;
        crosshairOutlineOpacity = Math.clamp(crosshairOutlineOpacity, 0, 100);
        crosshairOutlineWidth = Math.clamp(crosshairOutlineWidth, 1, 3);
        if (crosshairImage == null) crosshairImage = "";
        crosshairImageSize = Math.clamp(crosshairImageSize, 8, 64);
        if (attackIndicator == null) attackIndicator = AttackIndicatorStyle.VANILLA;
        attackIndicatorColor &= 0xFFFFFF;
        attackIndicatorReadyColor &= 0xFFFFFF;
        attackIndicatorDim = Math.clamp(attackIndicatorDim, 0, 100);
        attackIndicatorScale = Math.clamp(attackIndicatorScale, 50, 300);
        attackIndicatorOffset = Math.clamp(attackIndicatorOffset, -24, 40);
        if (attackIndicatorImage == null) attackIndicatorImage = "";
        return this;
    }

    private static float bound(float v, float min, float max, float fallback) {
        return Float.isFinite(v) ? Math.clamp(v, min, max) : fallback;
    }

    public String toJson() { return GSON.toJson(this); }

    /** Null when the text is not a profile. */
    public static HudProfile fromJson(String json) {
        try {
            HudProfile p = GSON.fromJson(json, HudProfile.class);
            return p == null ? null : p.normalize();
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** A compact string for the clipboard. */
    public String share() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(bytes)) {
            zip.write(new Gson().toJson(this).getBytes(StandardCharsets.UTF_8));
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return SHARE_PREFIX + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    /** Reads a shared string or plain profile JSON; null when it is neither, or implausibly large. */
    public static HudProfile unshare(String shared) {
        if (shared == null) return null;
        String text = shared.strip();
        if (text.length() > MAX_SHARE) return null;
        if (text.startsWith("{")) return text.contains("\"widgets\"") ? fromJson(text) : null;
        if (!text.startsWith(SHARE_PREFIX)) return null;
        try (GZIPInputStream zip = new GZIPInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(text.substring(SHARE_PREFIX.length()))))) {
            byte[] json = zip.readNBytes(MAX_SHARE + 1);
            return json.length > MAX_SHARE ? null : fromJson(new String(json, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException error) {
            return null;
        }
    }

    // ------------------------------------------------------------------ ready-made widgets and layouts

    public static Widget text(String name, String format, HudLayout.Anchor anchor, float x, float y) {
        Widget w = new Widget(Type.TEXT, name, anchor, x, y);
        w.text = format;
        return w;
    }

    public static Widget items(String name, HudLayout.Anchor anchor, float x, float y, String... ids) {
        Widget w = new Widget(Type.ITEMS, name, anchor, x, y);
        for (String id : ids) w.items.add("minecraft:" + id);
        return w;
    }

    /** What the editor's Add list offers, each a fresh widget in the middle of the screen. */
    public static List<Widget> catalogue() {
        HudLayout.Anchor c = HudLayout.Anchor.CENTER;
        return List.of(
                text("FPS", "{fps} FPS", c, 0, -60),
                text("Ping", "{ping} ms", c, 0, -48),
                text("Coordinates", "{x} {y} {z}\\n{facing} · {biome}", c, 0, -36),
                text("Speed", "{speed} m/s", c, 0, -24),
                text("CPS", "{cpsl} | {cpsr} CPS", c, 0, -12),
                text("Combo and reach", "{if combo>0}{combo} combo{else}No combo{/if}\\n{reach} m", c, 0, 0),
                text("Server and TPS", "{server}\\n{tps} TPS", c, 0, 12),
                text("Clock and memory", "{clock} · {daytime}\\n{mem}% RAM", c, 0, 24),
                text("Totem pops", "{if targetpops>0}{target}: {targetpops} pops\\n{/if}You: {mypops} pops", c, 0, 36),
                text("Custom text", "{#8AB4FF}{fps}{/#} fps {if totems<2}{#FF5555}LOW TOTEMS{/#}{/if}", c, 0, 48),
                new Widget(Type.KEYSTROKES, "Keystrokes", c, -90, 0),
                items("Item counters", c, 90, 0, "totem_of_undying", "ender_pearl", "golden_apple", "arrow"),
                items("Crystal kit", c, 90, 24, "totem_of_undying", "end_crystal", "obsidian", "respawn_anchor", "glowstone", "experience_bottle"),
                new Widget(Type.ARMOR, "Armour status", c, 90, 48),
                new Widget(Type.EFFECTS, "Potion effects", c, -90, 48),
                new Widget(Type.COMPASS, "Compass", c, 0, -90),
                new Widget(Type.TARGET, "Target", c, 0, 70),
                new Widget(Type.ALERTS, "Low warnings", c, 0, 96),
                new Widget(Type.INVENTORY, "Inventory", c, 0, 130),
                new Widget(Type.SCOREBOARD, "Scoreboard", c, 140, 0),
                new Widget(Type.PACE, "Speed graph", c, 0, 54),
                new Widget(Type.WEATHER, "Weather", c, 0, -54));
    }

    public static final List<String> PRESETS = List.of("PvP", "Crystal", "Info", "Field", "Minimal", "Empty");

    /** A starting layout. Only the widgets change; the theme and switches are kept. */
    public static List<Widget> preset(String name) {
        List<Widget> out = new ArrayList<>();
        switch (name) {
            case "PvP" -> {
                // Chat owns the bottom left and the music display the top middle: nothing sits there.
                out.add(text("FPS and ping", "{fps} FPS · {ping} ms", HudLayout.Anchor.TOP_LEFT, 4, 4));
                out.add(new Widget(Type.KEYSTROKES, "Keystrokes", HudLayout.Anchor.TOP_LEFT, 4, 20));
                out.add(new Widget(Type.ARMOR, "Armour status", HudLayout.Anchor.BOTTOM_RIGHT, -4, -4));
                out.add(new Widget(Type.EFFECTS, "Potion effects", HudLayout.Anchor.LEFT, 4, 0));
                out.add(items("Item counters", HudLayout.Anchor.BOTTOM, 150, -4, "golden_apple", "ender_pearl", "arrow", "totem_of_undying"));
                Widget combo = text("Combo and reach", "{combo} combo · {reach} m", HudLayout.Anchor.TOP, 0, 28);
                combo.rule = Rule.IN_COMBAT;
                out.add(combo);
                out.add(new Widget(Type.ALERTS, "Low warnings", HudLayout.Anchor.CENTER, 0, 50));
            }
            case "Crystal" -> {
                out.add(text("FPS and ping", "{fps} FPS · {ping} ms", HudLayout.Anchor.TOP_LEFT, 4, 4));
                out.add(items("Crystal kit", HudLayout.Anchor.BOTTOM, 0, -64, "totem_of_undying", "end_crystal", "obsidian",
                        "respawn_anchor", "glowstone", "ender_pearl", "golden_apple", "experience_bottle"));
                out.add(new Widget(Type.ARMOR, "Armour status", HudLayout.Anchor.BOTTOM_RIGHT, -4, -4));
                out.add(new Widget(Type.TARGET, "Target", HudLayout.Anchor.TOP, 0, 28));
                out.add(text("Totem pops", "{if targetpops>0}{target}: {targetpops} pops\\n{/if}You: {mypops} pops", HudLayout.Anchor.TOP_RIGHT, -4, 56));
                out.add(new Widget(Type.ALERTS, "Low warnings", HudLayout.Anchor.CENTER, 0, 50));
            }
            case "Info" -> {
                out.add(new Widget(Type.COMPASS, "Compass", HudLayout.Anchor.TOP, 0, 28));
                out.add(text("Coordinates", "{x} {y} {z}\\n{facing} · {biome}\\nLight {light}", HudLayout.Anchor.TOP_LEFT, 4, 4));
                out.add(text("Clock and memory", "{clock} · {daytime}\\n{mem}% RAM\\n{fps} FPS · {tps} TPS", HudLayout.Anchor.LEFT, 4, 0));
            }
            case "Field" -> {
                out.add(new Widget(Type.COMPASS, "Compass", HudLayout.Anchor.TOP, 0, 31));
                out.add(new Widget(Type.WEATHER, "Weather", HudLayout.Anchor.TOP_LEFT, 8, 8));
                out.add(text("Location", "{biome}  ·  {daytime}\\n{x}   {y}   {z}", HudLayout.Anchor.TOP_LEFT, 8, 46));
                out.add(new Widget(Type.PACE, "Speed graph", HudLayout.Anchor.BOTTOM_RIGHT, -8, -8));
            }
            case "Minimal" -> out.add(text("FPS and ping", "{fps} FPS · {ping} ms", HudLayout.Anchor.TOP_LEFT, 4, 4));
            default -> { }
        }
        return out;
    }
}
