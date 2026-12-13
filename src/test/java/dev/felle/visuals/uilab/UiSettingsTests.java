package dev.felle.visuals.uilab;

import java.nio.file.Files;

/** User settings survive migration, malformed values and a save/load round trip. */
public final class UiSettingsTests {
    public static void main(String[] args) throws Exception {
        require(UiSettings.UiFont.smoothAtlas("fellesvisuals:ui_inter_2/0", false), "Inter uses the detailed font sampler");
        require(UiSettings.UiFont.smoothAtlas("fellesvisuals:ui_nunito_6/3", false), "Nunito uses the detailed font sampler");
        require(!UiSettings.UiFont.smoothAtlas("minecraft:default/0", false), "Minecraft's pixel font keeps its own sampling");
        require(!UiSettings.UiFont.smoothAtlas("fellesvisuals:lyrics_script/0", false), "World lyrics keep their own sampling");
        require(!UiSettings.UiFont.smoothAtlas("othermod:ui_inter_2/0", false), "Other mods keep their own sampling");
        require(!UiSettings.UiFont.smoothAtlas("fellesvisuals:ui_inter_2/0", true), "Colour glyphs keep their own sampling");
        var dir = Files.createTempDirectory("fv-ui-settings");
        var file = dir.resolve("ui.json");
        try {
            Files.writeString(file, "{\"floatingHotbar\":true,\"accent\":123}");
            var legacy = UiSettings.load(file);
            require(!legacy.fontShadow && !new UiSettings().fontShadow, "Font shadows default off for new and existing configurations");
            require(legacy.hotbarLift == 5f, "Floating hotbar migrates to five-pixel lift");
            Files.writeString(file, "{\"floatingHotbar\":true,\"hotbarLift\":0,\"hotbarScale\":3,\"slotGap\":-2,\"outlineStrength\":9,\"shadowStrength\":-1}");
            var bounded = UiSettings.load(file);
            require(bounded.hotbarLift == 0f, "Explicit lift overrides old Floating");
            require(bounded.hotbarScale == 1.5f && bounded.slotGap == 0f, "Hotbar geometry is bounded");
            require(bounded.outlineStrength == 1f && bounded.shadowStrength == 0f, "Panel strength is bounded");
            bounded.theme = UiSettings.Theme.CUSTOM; bounded.customColor = 0x123456;
            bounded.rainbowAccent = true; bounded.tooltipAccentEdge = false; bounded.selectionGlide = 8; bounded.hoverSpeed = 12;
            bounded.fontShadow = true;
            bounded.save(file);
            var restored = UiSettings.load(file);
            require(restored.fontShadow, "Font shadows can be enabled and survive save/load");
            require(restored.theme == UiSettings.Theme.CUSTOM && restored.customColor == 0x123456, "Custom theme survives save");
            require(restored.rainbowAccent && !restored.tooltipAccentEdge && restored.selectionGlide == 8 && restored.hoverSpeed == 12, "Motion and tooltip controls survive save");
            require(restored.glassColor() == 0x123456, "Custom colour feeds glass rendering");
            restored.rainbowAccent = false; restored.accent = 0xABCDEF;
            require(restored.accentColor() == 0xABCDEF, "Static accent feeds rendering");
            restored.rainbowAccent = true;
            require((restored.accentColor() & 0xFF000000) == 0, "Rainbow accent is an RGB colour");
            restored.hotbarScale = Float.NaN; restored.hotbarLift = Float.POSITIVE_INFINITY;
            restored.slotGap = 100; restored.selectionGlide = 0; restored.hoverSpeed = 90;
            restored.normalize();
            require(restored.hotbarScale == 1 && restored.hotbarLift == 0 && restored.slotGap == 8 && restored.selectionGlide == 1 && restored.hoverSpeed == 60, "Nonfinite and out-of-range geometry and motion recover");
            // Templates: a legacy look becomes Dark; switching keeps edits; the font is not part of a template.
            Files.writeString(file, "{\"theme\":\"PLUM\",\"opacity\":0.5,\"font\":\"INTER\"}");
            var templated = UiSettings.load(file);
            require(templated.templates.size() == 12 && templated.activeTemplate == UiSettings.DARK, "Old files get twelve styles, Dark active");
            require(templated.theme == UiSettings.Theme.PLUM, "The old look is kept as Dark");
            templated.selectTemplate(UiSettings.LIGHT);
            require(templated.theme == UiSettings.Theme.CUSTOM && templated.font == UiSettings.UiFont.INTER, "Light brings its look and leaves the font alone");
            templated.customColor = 0x445566;
            templated.selectTemplate(UiSettings.DARK);
            require(templated.theme == UiSettings.Theme.PLUM, "Switching back restores Dark's edits");
            templated.selectTemplate(UiSettings.LIGHT);
            require(templated.customColor == 0x445566, "Light kept its edit");
            templated.enabled = true; templated.hotbar = false; templated.tintIcons = true;
            templated.fontShadow = true;
            templated.resetTemplates();
            require(templated.customColor != 0x445566 && templated.enabled && !templated.hotbar && templated.tintIcons,
                "Reset restores the look but not the element switches or the status bar options");
            require(templated.fontShadow, "Font shadow preference is independent of panel templates");
            templated.save(file);
            var reloaded = UiSettings.load(file);
            require(reloaded.activeTemplate == UiSettings.LIGHT && reloaded.font == UiSettings.UiFont.INTER, "The active template and font survive save");
            // The four-template version: Midnight becomes Dark, Frost becomes Light, Clear stays, Ocean goes.
            var four = new com.google.gson.JsonArray();
            for (String name : new String[] {"frost", "ocean", "midnight", "clear"}) {
                var look = new com.google.gson.JsonObject();
                look.addProperty("customColor", name.hashCode() & 0xFFFFFF);
                four.add(look);
            }
            var oldFile = new com.google.gson.JsonObject();
            oldFile.add("templates", four);
            oldFile.addProperty("activeTemplate", 0);
            Files.writeString(file, oldFile.toString());
            var migrated = UiSettings.load(file);
            require(migrated.templates.size() == 12 && migrated.activeTemplate == UiSettings.LIGHT, "Frost, the active one, becomes Light");
            require(migrated.templates.get(UiSettings.DARK).get("customColor").getAsInt() == ("midnight".hashCode() & 0xFFFFFF), "Midnight's edits become Dark");
            require(migrated.templates.get(UiSettings.CLEAR).get("customColor").getAsInt() == ("clear".hashCode() & 0xFFFFFF), "Clear keeps its edits");
            // Legacy ten-style files keep the entire edited library and active selection.
            var ten = UiSettings.fresh();
            ten.selectTemplate(UiSettings.SAKURA);
            ten.accent = 0xFEDCBA;
            ten.selectTemplate(UiSettings.NEON);
            ten.templates = ten.templates.subList(0, 10);
            var extended = UiSettings.fromJson(ten.toJson());
            extended.normalize();
            require(extended.activeTemplate == UiSettings.NEON && extended.templates.size() == 12, "append new templates");
            extended.selectTemplate(UiSettings.SAKURA);
            require(extended.accent == 0xFEDCBA, "edited template survives migration");
            extended.selectTemplate(UiSettings.BOREALIS);
            require(extended.sheen > 0 && extended.selection == UiSettings.Selection.DOCK, "new finishes available");
            require(java.util.Arrays.equals(UiSettings.TEMPLATE_NAMES, new String[] {"Vanilla", "Vanilla Clear", "Vanilla Dark",
                "Dark", "Light", "Clear", "Midnight", "Neon", "Mono", "Sakura", "Borealis", "Kintsugi"}), "The style names, in order");
            var styles = UiSettings.fresh();
            require(styles.activeTemplate == UiSettings.DARK && styles.surface == UiSettings.Surface.GLASS, "New installs start on Dark glass");
            styles.selectTemplate(UiSettings.VANILLA);
            require(styles.surface == UiSettings.Surface.VANILLA && styles.vanillaTint == 0xFFFFFF && styles.opacity == 1f && styles.plainVanilla(),
                "Vanilla is Minecraft's own look, untouched");
            require(styles.plainHotbar(), "and Minecraft draws its own hotbar, animations included");
            styles.hotbarScale = 1.2f;
            require(!styles.plainHotbar() && styles.plainVanilla(), "a resized vanilla hotbar is drawn by the interface");
            styles.hotbarScale = 1f;
            require(UiSettings.tint(0xFFFFFFFF, 0x808080, 0.5f) == 0x80808080, "tinting multiplies colour and alpha");
            styles.selectTemplate(UiSettings.VANILLA_CLEAR);
            require(styles.surface == UiSettings.Surface.VANILLA && styles.opacity < 0.7f && !styles.plainVanilla(), "Vanilla Clear is see-through vanilla");
            require(!styles.dimBehindScreens && !styles.blurBehindScreens, "A see-through style keeps the world in view behind inventories");
            styles.selectTemplate(UiSettings.VANILLA_DARK);
            require(styles.surface == UiSettings.Surface.VANILLA && styles.vanillaDark() && styles.opacity == 1f, "Vanilla Dark is darkened vanilla");
            for (int i = UiSettings.DARK; i < UiSettings.TEMPLATE_NAMES.length; i++) {
                styles.selectTemplate(i);
                require(styles.surface == UiSettings.Surface.GLASS, UiSettings.TEMPLATE_NAMES[i] + " is a glass style");
            }
            var seen = new java.util.HashSet<String>();
            for (int i = 0; i < UiSettings.TEMPLATE_NAMES.length; i++) seen.add(UiSettings.startingLook(i).toString());
            require(seen.size() == 12, "No two styles start identical");
            // A three-template file from before: its edited looks move to their new places and stay glass.
            var three = new com.google.gson.JsonArray();
            for (int colour : new int[] {0x111111, 0x222222, 0x333333}) {
                var look = new com.google.gson.JsonObject();
                look.addProperty("theme", "CUSTOM");
                look.addProperty("customColor", colour);
                three.add(look);
            }
            var older = new com.google.gson.JsonObject();
            older.add("templates", three);
            older.addProperty("activeTemplate", 2);
            older.addProperty("theme", "CUSTOM");
            older.addProperty("customColor", 0x333333);
            Files.writeString(file, older.toString());
            var upgraded = UiSettings.load(file);
            require(upgraded.activeTemplate == UiSettings.CLEAR && upgraded.customColor == 0x333333, "The active look stays active");
            upgraded.selectTemplate(UiSettings.VANILLA_DARK);
            upgraded.selectTemplate(UiSettings.DARK);
            require(upgraded.customColor == 0x111111 && upgraded.surface == UiSettings.Surface.GLASS,
                "An old Dark keeps its edits and is glass again after a vanilla style");
            upgraded.selectTemplate(UiSettings.LIGHT);
            require(upgraded.customColor == 0x222222, "Old Light edits kept");
            var xp = UiSettings.fresh();
            xp.xpThickness = 9; xp.xpColor = 0xFF123456; xp.normalize();
            require(xp.xpThickness == 3f && xp.xpColor == 0x123456 && xp.hotbarBackground && !xp.tintIcons, "Bar options are bounded and default to vanilla");
            Files.writeString(file, "[]");
            require(UiSettings.load(file).theme == UiSettings.Theme.DARK, "Malformed root recovers to defaults");
            System.out.println("Interface settings migration tests passed");
        } finally { Files.deleteIfExists(file); Files.deleteIfExists(dir); }
    }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
