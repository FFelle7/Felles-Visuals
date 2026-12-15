package dev.felle.visuals.ui;

import dev.felle.visuals.motion.MotionBlur;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.SceneGallery;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.uilab.hud.HudRuntime;
import java.util.List;
import java.util.Locale;

final class StudioPages {
    private StudioPages() {}
    static HubPage motion(FellesHubScreen hub) {
        var c = MotionBlur.CONFIG;
        Runnable custom = () -> { c.preset = "Custom"; MotionBlur.save(); };
        return new HubPage("motion", "Motion Blur", "Camera motion and temporal blur", Glass.ICON_PLAY, 0x9EBEFF,
            new ToggleControl(() -> c.enabled, v -> { c.enabled = v; MotionBlur.save(); }),
            () -> c.enabled ? c.preset + " · " + c.engine.label + " · changes apply live" : "Motion blur off", () -> List.of(
            new Section("Blur presets",
                new Row("", "The same turn at 200°/s. Picking a preset enables blur and replaces the current settings.",
                    SceneGallery.motion(c)),
                new Row("About", "What the selected preset is for.", new dev.felle.visuals.ui.lab.InfoControl(() -> {
                    var preset = MotionBlur.preset(c.preset);
                    return preset != null ? preset.about() : "Your own profile, shaped in the lab.";
                }))),
            new Section("Quick controls",
                new Row("Streak length", "How long the streaks along turns are: about 0.4 matches a 60 fps camera shutter, 1.0 a film camera.",
                    new SliderControl(0, 2, 0.05, () -> c.streak, v -> { c.streak = (float) v; custom.run(); },
                        v -> String.format(Locale.ROOT, "%.0f ms", v * 22)), () -> c.engine != MotionBlur.Engine.TEMPORAL),
                new Row("Trail", "How long earlier frames linger (frame blend). Adds smoothness, and a little lag.",
                    new SliderControl(0, 2, 0.05, () -> c.strength, v -> { c.strength = (float) v; custom.run(); },
                        v -> String.format(Locale.ROOT, "%.0f ms", MotionBlur.shutterSeconds((float) v) * 1000f)), () -> c.engine != MotionBlur.Engine.DIRECTIONAL),
                new Row("Edge protection", "Keep foreground outlines separate from the sky and distant blocks.",
                    new SliderControl(0, 1, 0.05, () -> c.edgeGuard, v -> { c.edgeGuard = (float) v; custom.run(); },
                        v -> String.format(Locale.ROOT, "%.0f%%", v * 100)), () -> c.engine != MotionBlur.Engine.TEMPORAL),
                new Row("Sharp centre", "Keep a circle round the crosshair sharp, for aiming.",
                    new SliderControl(0, 0.45, 0.01, () -> c.clarityRadius, v -> { c.clarityRadius = (float) v; custom.run(); },
                        v -> String.format(Locale.ROOT, "%.0f%%", v * 100))),
                new Row("Combat clarity", "How much blur steps back while you fight.",
                    new SliderControl(0, 1, 0.05, () -> c.combatClarity, v -> { c.combatClarity = (float) v; custom.run(); },
                        v -> String.format(Locale.ROOT, "%.0f%%", v * 100)))),
            new Section("Motion Blur Lab",
                new Row("Live preview", "Every control, the response curve and a live A/B preview.",
                    new ButtonControl("Open lab", true, () -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                        new dev.felle.visuals.motion.MotionLabScreen(hub))))),
            ShareRows.section(dev.felle.visuals.share.SharedLook.MOTION)));
    }

    /** The glass interface: the lab, and the master switch. */
    static HubPage ui(FellesHubScreen hub) {
        var s = dev.felle.visuals.uilab.GlassUi.settings();
        return new HubPage("interface", "Interface", "Templates, fonts, status bars and glass menus", Glass.ICON_HOME, 0x8AB4FF,
                new ToggleControl(() -> s.enabled, v -> { s.enabled = v; dev.felle.visuals.uilab.GlassUi.save(); }),
                () -> !s.enabled ? "Vanilla interface" : (s.hotbar ? "Glass hotbar" : "Vanilla hotbar") + (s.tooltips ? " · tooltips" : "")
                        + (s.buttons ? " · buttons" : ""),
                () -> List.of(new HubPage.Section("UI theme presets",
                        new HubPage.Row("", "Three vanilla styles and nine glass looks. Each keeps your changes.",
                                new dev.felle.visuals.uilab.TemplateCards(s, i -> { s.selectTemplate(i); dev.felle.visuals.uilab.GlassUi.save(); })),
                        new HubPage.Row("Customise", "Colours, panels, font, hotbar, status bars and screens, with a live preview.",
                                new ButtonControl("Open the lab", true, () -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(new dev.felle.visuals.uilab.UiLabScreen(hub))))),
                        new HubPage.Section("Elements",
                                uiToggle("Hotbar", "A glass hotbar whose selection glides between slots.", () -> s.hotbar, v -> s.hotbar = v),
                                uiToggle("Status bars", "Health, hunger, armour, air and experience in the template's style.", () -> s.statusBars, v -> s.statusBars = v),
                                uiToggle("Inventories", "Inventories, chests and every other container.", () -> s.inventories, v -> s.inventories = v),
                                uiToggle("Tooltips", "Item tooltips on glass.", () -> s.tooltips, v -> s.tooltips = v),
                                uiToggle("Buttons", "Menu buttons as glass.", () -> s.buttons, v -> s.buttons = v),
                                uiToggle("Sliders and text fields", "Option sliders and typing fields.", () -> s.controls, v -> s.controls = v),
                                uiToggle("Menu backgrounds", "Options and world lists on the template's glass.", () -> s.menus, v -> s.menus = v)),
                        new HubPage.Section("Screens",
                                uiToggle("Dim behind screens", "The dark tint over the world when an inventory or menu opens.", () -> s.dimBehindScreens, v -> s.dimBehindScreens = v),
                                uiToggle("Blur behind screens", "The blur over the world when a screen opens.", () -> s.blurBehindScreens, v -> s.blurBehindScreens = v)),
                ShareRows.section(dev.felle.visuals.share.SharedLook.INTERFACE)));
    }

    static HubPage hud(FellesHubScreen hub) {
        return new HubPage("hud", "HUD", "Widgets, crosshair and overlays", Glass.ICON_MONITOR, 0x72DCC6,
                new ToggleControl(HudRuntime::enabled, v -> {
                    HudRuntime.profile().enabled = v;
                    HudRuntime.save();
                }),
                () -> HudRuntime.enabled() ? HudRuntime.profile().widgets.size() + " widgets" : "HUD customisation off",
                () -> List.of(new Section("Widgets and overlays",
                        new Row("HUD editor", "Arrange widgets, edit their style and manage vanilla overlays. Shortcut is Right Control.",
                                new ButtonControl("Open HUD editor", true, () -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(
                                        new dev.felle.visuals.uilab.hud.HudEditorScreen(hub))))),
                        ShareRows.section(dev.felle.visuals.share.SharedLook.HUD)));
    }

    private static HubPage.Row uiToggle(String label, String hint, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set) {
        var s = dev.felle.visuals.uilab.GlassUi.settings();
        return new HubPage.Row(label, hint, new ToggleControl(get, v -> { set.accept(v); dev.felle.visuals.uilab.GlassUi.save(); }), () -> s.enabled);
    }

    private static com.google.gson.JsonObject customGrade;

    /** Color Correction: a preset or your own colour grade and fog, plus the matching grass, leaves and water. */
    static HubPage colorCorrection() {
        var w = dev.felle.visuals.worldcolor.WorldColors.CONFIG;
        Runnable save = dev.felle.visuals.worldcolor.WorldColors::save;
        // Grade and fog apply live; only block colours need the world redrawn.
        Runnable custom = () -> { w.preset = "Custom"; save.run(); };
        Runnable blocks = () -> { dev.felle.visuals.worldcolor.WorldColors.changed(); custom.run(); };
        var presets = dev.felle.visuals.worldcolor.WorldColors.PRESETS;
        java.util.function.Supplier<java.util.List<String>> names = () -> {
            var list = new java.util.ArrayList<>(presets.stream().map(dev.felle.visuals.worldcolor.WorldColors.Preset::name).toList());
            if (w.preset.equals("Custom") || customGrade != null) list.add("Custom");
            return list;
        };
        java.util.function.Consumer<Boolean> enable = v -> {
            w.enabled = v;
            if (w.recolourBlocks) dev.felle.visuals.worldcolor.WorldColors.changed();
            save.run();
        };
        java.util.function.BooleanSupplier recolour = () -> w.recolourBlocks;
        return new HubPage("colorcorrection", "Color Correction", "Colour grade, fog and biome colours for the whole world", Glass.ICON_PALETTE, 0xF29CC4,
                new ToggleControl(() -> w.enabled, enable),
                () -> w.enabled ? w.preset : "Natural colours",
                java.util.List.of(
                        new HubPage.Section("Preset",
                                new HubPage.Row("Colour the world", "A colour grade and fog over everything. Only you see it.",
                                        new ToggleControl(() -> w.enabled, enable)),
                                new HubPage.Row("Preset", "Sakura, Golden Hour, Frost, Neon Night, Mystic, Desert Haze, Moody or Vivid.",
                                        new dev.felle.visuals.ui.control.CycleControl<>(names, n -> n, () -> w.preset, n -> {
                                            // Your own grade stays in the list, so cycling through presets never loses it.
                                            var fields = dev.felle.visuals.theme.SettingsLayer.allFields(w);
                                            if (w.preset.equals("Custom")) customGrade = dev.felle.visuals.theme.SettingsLayer.capture(w, fields);
                                            if (n.equals("Custom") && customGrade != null) {
                                                boolean enabled = w.enabled;
                                                dev.felle.visuals.theme.SettingsLayer.restore(w, customGrade, dev.felle.visuals.theme.SettingsLayer.capture(w, fields));
                                                w.enabled = enabled;
                                                dev.felle.visuals.worldcolor.WorldColors.changed();
                                            } else presets.stream().filter(p -> p.name().equals(n)).findFirst()
                                                .ifPresent(dev.felle.visuals.worldcolor.WorldColors::applyPreset);
                                            save.run();
                                        }))),
                        new HubPage.Section("Colour grade",
                                new HubPage.Row("Tint", "The colour the whole picture leans toward.",
                                        new dev.felle.visuals.ui.control.ColorWheelControl(() -> w.tint, c -> { w.tint = c; custom.run(); })),
                                new HubPage.Row("Tint strength", "Zero keeps the world's own colours.",
                                        new SliderControl(0, 1, 0.05, () -> w.tintAmount, v -> { w.tintAmount = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%")),
                                new HubPage.Row("Saturation", "Zero is black and white; above 100% is extra vivid.",
                                        new SliderControl(0, 2, 0.05, () -> w.saturation, v -> { w.saturation = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%")),
                                new HubPage.Row("Contrast", "Deeper shadows and brighter highlights.",
                                        new SliderControl(0.5, 1.5, 0.01, () -> w.contrast, v -> { w.contrast = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%")),
                                new HubPage.Row("Brightness", "Lift or lower the whole picture.",
                                        new SliderControl(0.5, 1.5, 0.01, () -> w.brightness, v -> { w.brightness = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%")),
                                new HubPage.Row("Vignette", "Darker corners.",
                                        new SliderControl(0, 0.6, 0.01, () -> w.vignette, v -> { w.vignette = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%"))),
                        new HubPage.Section("Fog",
                                new HubPage.Row("Fog colour", "Distant land fades into this colour, as bright as the time of day.",
                                        new dev.felle.visuals.ui.control.ColorWheelControl(() -> w.fogColor, c -> { w.fogColor = c; custom.run(); })),
                                new HubPage.Row("Fog colour strength", "Zero keeps the normal fog colour.",
                                        new SliderControl(0, 1, 0.05, () -> w.fogAmount, v -> { w.fogAmount = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%")),
                                new HubPage.Row("Fog thickness", "Zero is normal distance; higher brings a haze closer.",
                                        new SliderControl(0, 1, 0.05, () -> w.fogDensity, v -> { w.fogDensity = (float) v; custom.run(); }, v -> Math.round(v * 100) + "%"))),
                        new HubPage.Section("Leaves, grass and water",
                                new HubPage.Row("Recolour blocks", "Also give leaves, grass and water the preset's colours. Off keeps them natural.",
                                        new ToggleControl(recolour, v -> { w.recolourBlocks = v; dev.felle.visuals.worldcolor.WorldColors.changed(); save.run(); })),
                                new HubPage.Row("Leaves", "Oak, jungle, acacia, dark oak, mangrove leaves and vines.",
                                        new dev.felle.visuals.ui.control.ColorWheelControl(() -> w.foliage, c -> { w.foliage = c; blocks.run(); }), recolour),
                                new HubPage.Row("Grass", "Grass blocks, grass and ferns.",
                                        new dev.felle.visuals.ui.control.ColorWheelControl(() -> w.grass, c -> { w.grass = c; blocks.run(); }), recolour),
                                new HubPage.Row("Water", "Water everywhere.",
                                        new dev.felle.visuals.ui.control.ColorWheelControl(() -> w.water, c -> { w.water = c; blocks.run(); }), recolour),
                                new HubPage.Row("Block colour strength", "How far biome colours move to yours.",
                                        new SliderControl(0, 1, 0.05, () -> w.strength, v -> { w.strength = (float) v; blocks.run(); },
                                                v -> Math.round(v * 100) + "%"), recolour))));
    }

}
