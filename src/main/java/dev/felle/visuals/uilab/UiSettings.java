package dev.felle.visuals.uilab;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Which parts of the vanilla interface wear the glass style, and how; saved to config/fellesvisuals/ui.json. */
public final class UiSettings {
    /** The glass's own colour, under the accent. */
    public enum Theme {
        DARK("Dark", 0x14161A), MIDNIGHT("Midnight", 0x0B1430), BLACK("Black", 0x050505), PLUM("Plum", 0x1E0F26), CUSTOM("Custom", 0x14161A);
        public final String label;
        public final int rgb;
        Theme(String label, int rgb) { this.label = label; this.rgb = rgb; }
    }

    /** The typeface for all game text while the interface is on. {@code id} is a font definition, null for Minecraft's own. */
    public enum UiFont {
        MINECRAFT("Minecraft", null), INTER("Inter", "fellesvisuals:ui_inter"), NUNITO("Nunito", "fellesvisuals:ui_nunito");
        public final String label, id;
        UiFont(String label, String id) { this.label = label; this.id = id; }

        /** Filtering belongs only to our detailed monochrome typefaces, never Minecraft's bitmap font. */
        public static boolean smoothAtlas(String atlas, boolean colored) {
            return !colored && (atlas.startsWith(INTER.id + "_") || atlas.startsWith(NUNITO.id + "_"));
        }
    }

    /** Append only. Existing files store their active style by index. */
    public static final String[] TEMPLATE_NAMES = {"Vanilla", "Vanilla Clear", "Vanilla Dark", "Dark", "Light",
        "Clear", "Midnight", "Neon", "Mono", "Sakura", "Borealis", "Kintsugi"};
    public static final int VANILLA = 0, VANILLA_CLEAR = 1, VANILLA_DARK = 2, DARK = 3, LIGHT = 4, CLEAR = 5,
        MIDNIGHT = 6, NEON = 7, MONO = 8, SAKURA = 9, BOREALIS = 10, KINTSUGI = 11;

    /** What panels, buttons and slots are made of. */
    public enum Surface {
        GLASS("Glass"), VANILLA("Vanilla");
        public final String label;
        Surface(String label) { this.label = label; }
    }
    /** Settings that belong to the interface as a whole, not to a template's look: elements, font and the status bars. */
    private static final java.util.Set<String> NOT_LOOK = java.util.Set.of("enabled", "hotbar", "tooltips", "buttons", "controls",
        "inventories", "menus", "statusBars", "previewHotbar", "previewTooltip", "previewButtons", "previewControls", "previewInventory",
        "previewMenu", "previewBars", "templates", "activeTemplate", "floatingHotbar", "font", "fontShadow",
        "showHealth", "showHunger", "showArmor", "showAir", "showXp", "showMountHealth", "tintIcons", "rainbowIcons",
        "healthColor", "hungerColor", "armorColor", "airColor", "xpCustom", "xpColor", "xpLevelColor", "xpRainbow", "xpThickness", "smoothXp");

    /** How the selected hotbar slot is marked. */
    public enum Selection {
        FILLED("Filled"), OUTLINE("Outline"), UNDERLINE("Line"), DOCK("Dock");
        public final String label;
        Selection(String label) { this.label = label; }
    }

    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean enabled = false;
    public boolean hotbar = true, tooltips = true, buttons = true, controls = true, inventories = true, menus = true;
    public Theme theme = Theme.DARK;
    public Surface surface = Surface.GLASS;
    /** The colour Minecraft's textures are multiplied by in the vanilla style; white leaves them as they are. */
    public int vanillaTint = 0xFFFFFF;
    public int accent = 0x8AB4FF, customColor = 0x14161A;
    public boolean rainbowAccent = false, tooltipAccentEdge = true;
    public float outlineStrength = 1f, shadowStrength = 1f, menuBackgroundDim = 1f;
    public float hotbarScale = 1f, slotGap = 2f, hotbarLift = 0f;
    public float selectionGlide = 22f, hoverSpeed = 18f;
    /** How solid the glass is, 0.3..1. */
    public float opacity = 0.75f;
    /** Corner radius in GUI pixels, 2..10. */
    public float roundness = 6f;
    public boolean edgeGlow = true;
    /** Amount of tinted light caught along the upper edge of the glass. */
    public float sheen = 0f;
    public boolean floatingHotbar = false;
    public Selection selection = Selection.FILLED;
    public UiFont font = UiFont.MINECRAFT;
    /** Optional drop shadow behind interface text; old configurations also start without it. */
    public boolean fontShadow = false;
    /** The dark tint and the blur laid over the world when a screen opens. */
    public boolean dimBehindScreens = true, blurBehindScreens = true;
    public boolean slotNumbers = false;
    /** Containers (inventories, chests): how solid the panel is (0 = clear, only the slots) and how strong the slot boxes are. */
    public float containerOpacity = 1f, containerSlots = 1f;
    /** Health, hunger, armour, air, experience and mount health. */
    public boolean statusBars = true;
    public boolean showHealth = true, showHunger = true, showArmor = true, showAir = true, showXp = true, showMountHealth = true;
    /** Minecraft's own icons, recoloured as they are drawn; off keeps them exactly as they are. */
    public boolean tintIcons = false, rainbowIcons = false;
    public int healthColor = 0xFF4D5E, hungerColor = 0xE8A54B, armorColor = 0xB8C4D2, airColor = 0x7FD0FF;
    /** The experience bar: its own colours, rainbow, thickness, and a smooth rounded bar instead of the sprite. */
    public boolean xpCustom = false, xpRainbow = false, smoothXp = false;
    public int xpColor = 0x8CE26B, xpLevelColor = 0x80FF20;
    public float xpThickness = 1f;
    /** The glass panel behind the hotbar's slots; off leaves only the slot boxes. */
    public boolean hotbarBackground = true;
    /** Edited copies of the templates; the active one mirrors the fields above. */
    public java.util.List<com.google.gson.JsonObject> templates;
    public int activeTemplate = DARK;

    /** What the UI Lab's stage shows; lab only. */
    public boolean previewHotbar = true, previewTooltip = true, previewButtons = true, previewControls = true,
        previewInventory = true, previewMenu = true, previewBars = true;

    void normalize() {
        accent &= 0xFFFFFF; customColor &= 0xFFFFFF;
        outlineStrength = bound(outlineStrength, 0f, 1f, 1f);
        shadowStrength = bound(shadowStrength, 0f, 1f, 1f);
        sheen = bound(sheen, 0f, 1f, 0f);
        menuBackgroundDim = bound(menuBackgroundDim, 0f, 1f, 1f);
        hotbarScale = bound(hotbarScale, 0.6f, 1.5f, 1f);
        slotGap = bound(slotGap, 0f, 8f, 2f);
        hotbarLift = bound(hotbarLift, 0f, 40f, 0f);
        selectionGlide = bound(selectionGlide, 1f, 60f, 22f);
        hoverSpeed = bound(hoverSpeed, 1f, 60f, 18f);
        if (theme == null) theme = Theme.DARK;
        if (selection == null) selection = Selection.FILLED;
        if (font == null) font = UiFont.MINECRAFT;
        healthColor &= 0xFFFFFF; hungerColor &= 0xFFFFFF; armorColor &= 0xFFFFFF; airColor &= 0xFFFFFF;
        xpColor &= 0xFFFFFF; xpLevelColor &= 0xFFFFFF;
        xpThickness = bound(xpThickness, 0.6f, 3f, 1f);
        if (surface == null) surface = Surface.GLASS;
        vanillaTint &= 0xFFFFFF;
        if (templates != null && templates.size() == 4 && !templates.contains(null)) {
            // The first four-template version: Midnight becomes Dark, Frost becomes Light, Clear stays, Ocean goes.
            var old = templates;
            templates = new java.util.ArrayList<>(java.util.List.of(old.get(2), old.get(0), old.get(3)));
            activeTemplate = switch (activeTemplate) { case 0 -> 1; case 3 -> 2; default -> 0; };
        }
        if (templates != null && templates.size() == 3 && !templates.contains(null)) {
            // Dark, Light and Clear move to their places among the ten, keeping their edits; they were always glass.
            var old = templates;
            templates = defaultTemplates();
            int[] places = {DARK, LIGHT, CLEAR};
            for (int i = 0; i < places.length; i++) {
                com.google.gson.JsonObject look = old.get(i).deepCopy();
                look.addProperty("surface", Surface.GLASS.name());
                look.addProperty("vanillaTint", 0xFFFFFF);
                templates.set(places[i], look);
            }
            activeTemplate = places[Math.clamp(activeTemplate, 0, 2)];
        }
        if (templates != null && templates.size() >= 10 && templates.size() < TEMPLATE_NAMES.length && !templates.contains(null)) {
            activeTemplate = Math.clamp(activeTemplate, 0, templates.size() - 1);
            templates = new java.util.ArrayList<>(templates);
            while (templates.size() < TEMPLATE_NAMES.length) templates.add(startingLook(templates.size()));
        }
        activeTemplate = Math.clamp(activeTemplate, 0, TEMPLATE_NAMES.length - 1);
        if (templates == null || templates.size() != TEMPLATE_NAMES.length || templates.contains(null)) {
            // First time with templates: the current look becomes Dark, the others start fresh.
            templates = defaultTemplates();
            templates.set(DARK, look());
            activeTemplate = DARK;
        }
        opacity = bound(opacity, 0.3f, 1f, 0.75f);
        roundness = bound(roundness, 2f, 10f, 6f);
        containerOpacity = bound(containerOpacity, 0f, 1f, 1f);
        containerSlots = bound(containerSlots, 0f, 3f, 1f);
    }

    private static float bound(float v, float min, float max, float fallback) { return Float.isFinite(v) ? Math.clamp(v, min, max) : fallback; }

    public int glassColor() { return theme == Theme.CUSTOM ? customColor : theme.rgb; }

    /** The vanilla style with nothing changed: Minecraft then draws these elements itself. */
    public boolean plainVanilla() { return surface == Surface.VANILLA && vanillaTint == 0xFFFFFF && opacity >= 0.999f; }

    /** Whether the vanilla hotbar is wanted exactly as Minecraft draws it, item animations and all. */
    public boolean plainHotbar() {
        return plainVanilla() && hotbarScale == 1f && hotbarLift == 0f && slotGap == 2f && !slotNumbers && hotbarBackground;
    }

    /** {@code argb} with its colour multiplied by {@code rgb} and its alpha by {@code alpha}. */
    public static int tint(int argb, int rgb, float alpha) {
        int a = Math.clamp(Math.round((argb >>> 24) * alpha), 0, 255);
        int r = (argb >> 16 & 255) * (rgb >> 16 & 255) / 255, g = (argb >> 8 & 255) * (rgb >> 8 & 255) / 255,
            b = (argb & 255) * (rgb & 255) / 255;
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** A tint dark enough that Minecraft's dark label text would not read on it. */
    public boolean vanillaDark() {
        return surface == Surface.VANILLA
            && (vanillaTint >> 16 & 255) * 0.3f + (vanillaTint >> 8 & 255) * 0.59f + (vanillaTint & 255) * 0.11f < 140f;
    }
    public int accentColor() {
        if (!rainbowAccent) return accent;
        return java.awt.Color.HSBtoRGB((System.nanoTime() / 1_000_000L % 12000) / 12000f, 0.55f, 1f) & 0xFFFFFF;
    }

    // ------------------------------------------------------------------ templates

    /** This look as JSON: every setting except the interface-wide ones. */
    public com.google.gson.JsonObject look() {
        com.google.gson.JsonObject all = GSON.toJsonTree(this).getAsJsonObject();
        for (String key : NOT_LOOK) all.remove(key);
        return all;
    }

    /** Takes on a template's look; settings it does not mention keep their value. */
    public void apply(com.google.gson.JsonObject look) {
        for (var entry : look.entrySet()) {
            if (NOT_LOOK.contains(entry.getKey())) continue;
            try {
                var field = UiSettings.class.getField(entry.getKey());
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                Object value = GSON.fromJson(entry.getValue(), field.getGenericType());
                if (value != null) field.set(this, value);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // An unknown or malformed key from an older file: the current value stays.
            }
        }
    }

    /** Everything that makes up this interface, for sharing: look, elements, font and bars; not the saved templates. */
    public com.google.gson.JsonObject shared() {
        com.google.gson.JsonObject all = GSON.toJsonTree(this).getAsJsonObject();
        all.remove("templates");
        all.remove("activeTemplate");
        all.keySet().removeIf(key -> key.startsWith("preview"));
        return all;
    }

    /** Takes on a shared interface ({@link #shared()}), switched on, kept as the active template's look. */
    public void adoptShared(com.google.gson.JsonObject in) {
        for (var entry : in.entrySet()) {
            String key = entry.getKey();
            if (key.equals("templates") || key.equals("activeTemplate") || key.startsWith("preview")) continue;
            try {
                var field = UiSettings.class.getField(key);
                int mods = field.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(mods) || java.lang.reflect.Modifier.isFinal(mods) || java.lang.reflect.Modifier.isTransient(mods)) continue;
                Object value = GSON.fromJson(entry.getValue(), field.getGenericType());
                if (value != null) field.set(this, value);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // A setting this version does not have, or a malformed value: the current one stays.
            }
        }
        enabled = true;
        normalize();
        templates.set(activeTemplate, look());
    }

    /** Stores the edits into the active template, then switches to another one. */
    public void selectTemplate(int index) {
        templates.set(activeTemplate, look());
        activeTemplate = Math.clamp(index, 0, TEMPLATE_NAMES.length - 1);
        // The starting look first: a saved template from an older version may not name every setting.
        apply(startingLook(activeTemplate));
        apply(templates.get(activeTemplate));
        normalize();
    }

    /** All templates back to their starting looks; the active one is applied. */
    public void resetTemplates() {
        templates = defaultTemplates();
        apply(templates.get(activeTemplate));
        normalize();
    }

    /** Copies every setting from another instance (undo in the lab). */
    public void copyFrom(UiSettings other) {
        for (var field : UiSettings.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            try { field.set(this, field.get(other)); } catch (IllegalAccessException ignored) { }
        }
    }

    public String toJson() { return GSON.toJson(this); }

    public static UiSettings fromJson(String json) { return GSON.fromJson(json, UiSettings.class); }

    public static java.util.List<com.google.gson.JsonObject> defaultTemplates() {
        java.util.List<com.google.gson.JsonObject> out = new java.util.ArrayList<>();
        for (int i = 0; i < TEMPLATE_NAMES.length; i++) out.add(startingLook(i));
        return out;
    }

    /** The look a template starts with. */
    public static com.google.gson.JsonObject startingLook(int index) {
        UiSettings s = new UiSettings();
        s.templates = java.util.List.of();
        switch (index) {
            case VANILLA -> { // Minecraft's own look, exactly.
                s.surface = Surface.VANILLA; s.opacity = 1f; s.accent = 0xFFFFFF;
            }
            case VANILLA_CLEAR -> { // The same textures, see-through.
                s.surface = Surface.VANILLA; s.opacity = 0.45f; s.accent = 0xFFFFFF; s.menuBackgroundDim = 0.5f;
                s.dimBehindScreens = false; s.blurBehindScreens = false;
            }
            case VANILLA_DARK -> { // The same textures, darkened.
                s.surface = Surface.VANILLA; s.opacity = 1f; s.vanillaTint = 0x5C5C60; s.accent = 0xFFFFFF;
            }
            case LIGHT -> { // Pale frosted glass with bright edges, a light grey that still carries white text.
                s.theme = Theme.CUSTOM; s.customColor = 0x8A9AB2; s.opacity = 0.62f; s.accent = 0xF4F7FF;
                s.roundness = 8f; s.outlineStrength = 1f; s.shadowStrength = 0.3f; s.edgeGlow = true; s.menuBackgroundDim = 0.35f;
            }
            case CLEAR -> { // Nearly invisible panels drawn by their outlines.
                s.theme = Theme.CUSTOM; s.customColor = 0x0C1016; s.opacity = 0.3f; s.accent = 0xFFFFFF;
                s.roundness = 4f; s.outlineStrength = 0.7f; s.shadowStrength = 0f; s.edgeGlow = false;
                s.selection = Selection.OUTLINE; s.menuBackgroundDim = 0.2f;
                s.dimBehindScreens = false; s.blurBehindScreens = false;
            }
            case MIDNIGHT -> { // Deep blue glass.
                s.theme = Theme.MIDNIGHT; s.accent = 0x7AA2FF; s.opacity = 0.82f; s.roundness = 8f;
            }
            case NEON -> { // Near-black with a hot pink edge.
                s.theme = Theme.CUSTOM; s.customColor = 0x0A0616; s.accent = 0xFF3DCB; s.opacity = 0.72f;
                s.roundness = 3f; s.selection = Selection.OUTLINE;
            }
            case MONO -> { // Flat black and white.
                s.theme = Theme.BLACK; s.accent = 0xFFFFFF; s.opacity = 0.55f; s.roundness = 2f; s.edgeGlow = false;
                s.outlineStrength = 0.35f; s.shadowStrength = 0f; s.selection = Selection.UNDERLINE; s.tooltipAccentEdge = false;
            }
            case SAKURA -> { // Warm plum glass with a blossom accent.
                s.theme = Theme.CUSTOM; s.customColor = 0x43202F; s.accent = 0xFF9CC6; s.opacity = 0.7f; s.roundness = 10f;
            }
            case BOREALIS -> {
                s.theme = Theme.CUSTOM; s.customColor = 0x071429; s.accent = 0x68F5DB;
                s.opacity = 0.88f; s.sheen = 0.91f; s.roundness = 7; s.shadowStrength = 0.7f;
                s.hotbarLift = 4; s.slotGap = 2; s.selection = Selection.DOCK;
                s.menuBackgroundDim = 0.48f; s.containerSlots = 0.82f;
            }
            case KINTSUGI -> {
                s.theme = Theme.CUSTOM; s.customColor = 0x1B141C; s.accent = 0xFFC576;
                s.opacity = 0.94f; s.sheen = 0.68f; s.roundness = 3; s.shadowStrength = 0.8f;
                s.hotbarLift = 3; s.slotGap = 3; s.selection = Selection.DOCK;
                s.menuBackgroundDim = 0.54f; s.containerSlots = 1.15f; s.edgeGlow = false;
            }
            default -> { } // Dark: the original dark glass.
        }
        return s.look();
    }

    /** Defaults with all templates ready. */
    public static UiSettings fresh() {
        UiSettings s = new UiSettings();
        s.normalize();
        return s;
    }

    public static UiSettings load(Path file) {
        if (!Files.exists(file)) return fresh();
        try {
            var json = com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            UiSettings settings = GSON.fromJson(json, UiSettings.class);
            if (settings != null && !json.has("hotbarLift") && settings.floatingHotbar) settings.hotbarLift = 5f;
            if (settings == null) throw new JsonParseException("empty");
            settings.normalize();
            return settings;
        } catch (IOException | RuntimeException error) {
            LOGGER.log(Level.WARNING, "Could not read interface settings; using defaults: " + file, error);
            return fresh();
        }
    }

    public void save(Path file) {
        normalize();
        templates.set(activeTemplate, look());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(temporary, GSON.toJson(this) + System.lineSeparator(), StandardCharsets.UTF_8);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            LOGGER.log(Level.WARNING, "Could not save interface settings: " + file, error);
        }
    }
}
