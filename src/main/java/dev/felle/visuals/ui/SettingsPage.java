package dev.felle.visuals.ui;

import dev.felle.visuals.menu.CustomMenuBackground;
import dev.felle.visuals.menu.MenuSettings;
import dev.felle.visuals.menu.MenuTheme;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.CycleControl;
import dev.felle.visuals.ui.control.ColorWheelControl;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import dev.felle.visuals.ui.lab.InfoControl;
import dev.felle.visuals.GraphicsTier;
import dev.felle.visuals.GraphicsTiers;
import java.util.List;
import java.util.Locale;

/** The hub's own settings: the FellesVisuals main menu and its live sky scene. */
final class SettingsPage {
    static final int ACCENT = 0x9AA8FF;
    /** What the last preset click did, shown at the top of the page. */
    private static String graphicsMessage = "";

    private SettingsPage() {}

    static HubPage create() {
        MenuSettings m = MenuSettings.get();
        Runnable save = MenuSettings::save;
        boolean lunar = MenuSettings.onLunar();
        Section menu = new Section("Main menu", List.of(
                new Row("FellesVisuals main menu", lunar ? "Lunar Client keeps its own main menu, so this one stays off there."
                        : "Replace Minecraft's title screen with the FellesVisuals one. Off gives you the vanilla menu.",
                        lunar ? new InfoControl(() -> "Lunar's own menu") : new ToggleControl(() -> m.customMenu, v -> { m.customMenu = v; save.run(); })),
                new Row("Button style", "Outlined glass with a bright edge, solid dark buttons, the original frosted glass, or Default: Minecraft's own buttons, logo and text.",
                        new SegmentedControl<>(List.of(MenuSettings.ButtonStyle.values()), b -> b.label, () -> m.buttonStyle, v -> { m.buttonStyle = v; save.run(); }),
                        () -> !lunar),
                new Row("Scene behind menus", lunar ? "Shows the scene behind Lunar's menu. In Lunar, pick its \"Vanilla\" theme to see it."
                        : "Shows the scene behind every menu outside a world, in place of the spinning panorama.",
                        new ToggleControl(() -> m.replacePanorama, v -> { m.replacePanorama = v; save.run(); }))));
        Section background = new Section("Main menu background", List.of(
                new Row("Custom background", (lunar ? "Use Lunar’s Vanilla theme and turn on Scene behind menus. " : "")
                        + "Media stretches to fill the screen without cropping. GIF, MP4, WebM, MOV and MKV loop with FFmpeg. "
                        + "If Windows doesn't have it, it is downloaded once (about 120 MB, from GitHub).",
                        new ButtonControl("Choose file", true, CustomMenuBackground::choose)),
                new Row("Loading screen background", "Show the same file behind a dark overlay while worlds and dimensions load.",
                        new ToggleControl(() -> m.loadingBackground, v -> { m.loadingBackground = v; save.run(); })),
                new Row("Include video audio", "Play the selected video's audio track while the background is shown.",
                        new ToggleControl(() -> m.includeVideoAudio, v -> { m.includeVideoAudio = v; save.run(); CustomMenuBackground.resetPlayback(); })),
                new Row("Video volume", "How loud the background video's sound is. Needs Include video audio.",
                        new SliderControl(0, 1, 0.05, () -> m.videoVolume, v -> { m.videoVolume = (float) v; save.run(); }, v -> Math.round(v * 100) + "%")),
                new Row("Zoom to fill","Zoom and crop the background to fill the screen instead of stretching it to fit.",
                        new ToggleControl(() -> m.zoomToFill, v -> { m.zoomToFill = v; save.run(); })),
                new Row("Status", "The selected file stays in its original location.",
                        new InfoControl(CustomMenuBackground::status)),
                new Row("Use preset scene", "Clear the custom background and show the selected scene.",
                        new ButtonControl("Use preset", false, CustomMenuBackground::reset))));
        Section scene = new Section("Scene", List.of(
                new Row("Sky", "Default is Minecraft's own spinning panorama; the others are the mod's skies. Scroll on the main menu to flip through them.",
                        new CycleControl<>(List.of(MenuTheme.values()), t -> t.label, () -> m.theme, v -> { m.theme = v; save.run(); })),
                new Row("Time of day", "Auto uses the time that suits the sky; or pick dawn, day, afternoon, sunset or night.",
                        new SegmentedControl<>(List.of(MenuTheme.MenuTime.values()), t -> t.label, () -> m.time, v -> { m.time = v; save.run(); })),
                new Row("Clouds", "The mod's volumetric clouds drifting across the menu sky.",
                        new ToggleControl(() -> m.clouds, v -> { m.clouds = v; save.run(); })),
                new Row("Brightness", "Make the menu sky brighter or darker.",
                        new SliderControl(0.5, 1.5, 0.05, () -> m.brightness, v -> { m.brightness = (float) v; save.run(); }, v -> Math.round(v * 100) + "%"))));
        Section view = new Section("View", List.of(
                new Row("Looking up", "How high above the horizon the view looks. Zero looks straight out over the horizon.",
                        new SliderControl(0, 35, 1, () -> m.tilt, v -> { m.tilt = (float) v; save.run(); }, v -> Math.round(v) + "°")),
                new Row("Motion", "How quickly the view sways and the sky animates. Zero holds it still.",
                        new SliderControl(0, 2, 0.05, () -> m.motion, v -> { m.motion = (float) v; save.run(); }, v -> String.format(Locale.ROOT, "%.2f×", v))),
                new Row("Parallax", "The view turns gently toward the mouse.",
                        new ToggleControl(() -> m.parallax, v -> { m.parallax = v; save.run(); }))));
        Section effects = new Section("Effects", List.of(
                new Row("Effect", "What drifts over the sky. Auto picks the one that suits the scene.",
                        new SegmentedControl<>(List.of(MenuTheme.MenuEffect.values()), e -> e.label, () -> m.effect, v -> { m.effect = v; save.run(); })),
                new Row("Amount", "How many snowflakes, petals or stars.",
                        new SliderControl(0.25, 2, 0.05, () -> m.effectAmount, v -> { m.effectAmount = (float) v; save.run(); }, v -> Math.round(v * 100) + "%"),
                        () -> m.activeEffect() != MenuTheme.MenuEffect.NONE)));
        var player = dev.felle.visuals.FellesVisualsClient.settings();
        List<Row> slots = java.util.Arrays.stream(dev.felle.visuals.cosmetics.CosmeticCategory.values())
                .map(c -> new Row("Show " + c.label.toLowerCase(Locale.ROOT), "Off takes " + c.label.toLowerCase(Locale.ROOT) + " out of the cosmetics tab, and you stop wearing them.",
                        new ToggleControl(() -> !c.hidden(player), v -> { c.setHidden(player, !v); dev.felle.visuals.FellesVisualsClient.saveSettings(); })))
                .toList();
        List<Row> visibility = new java.util.ArrayList<>(slots);
        visibility.add(new Row("Enable Imperfection", "Shows the cosmetics kept back by default: the Fire, Prismatic, Darkness, Rose Quartz, Divine Gold, Spectral Silver and Celestial Diamond sets, Bleeding Heart wings, both horns and the straw hat.",
                new ToggleControl(() -> player.enableImperfection, v -> { player.enableImperfection = v; dev.felle.visuals.FellesVisualsClient.saveSettings(); })));
        Section cosmetics = new Section("Cosmetics", visibility);
        var graphics = dev.felle.visuals.FellesVisualsClient.settings();
        Section preset = new Section("Graphics preset", List.of(
                new Row("Preset", "Low takes the heavy effects out; Ultra has everything on at its best. Sets this mod's sky, shadows, reflections, rain and lighting, "
                        + "and Minecraft's, Sodium's and Felles Optimizations' settings too when installed. Your earlier settings are saved for Undo.",
                        new SegmentedControl<>(List.of(GraphicsTier.values()), tier -> tier.label, () -> GraphicsTiers.current(graphics),
                                tier -> graphicsMessage = GraphicsTiers.choose(tier))),
                new Row("Undo preset", "Puts back every setting the preset changed, except any you have changed by hand since.",
                        new ButtonControl("Undo", true, () -> graphicsMessage = GraphicsTiers.undoChoice()), GraphicsTiers::canUndoChoice)));
        HubLook look = HubLook.get();
        Section appearance = new Section("Appearance", List.of(
                new Row("Background color", "Choose the window color. Bright colors are darkened to keep the text readable.",
                        new ColorWheelControl(() -> look.background, v -> { look.background = v; HubLook.save(); })),
                new Row("Transparency", "See more of the scene through the window.",
                        new SliderControl(0, .65, .05, () -> 1 - look.opacity, v -> { look.opacity = 1 - (float)v; HubLook.save(); }, v -> Math.round(v * 100) + "%")),
                new Row("Blur behind window", "Soften the world behind the hub and labs.",
                        new ToggleControl(() -> look.blur, v -> { look.blur = v; HubLook.save(); })),
                new Row("Accent", "Use each module's own color or one custom color across the menus.",
                        new SegmentedControl<>(List.of(HubLook.AccentMode.values()), v -> v.label, () -> look.accentMode, v -> { look.accentMode = v; HubLook.save(); })),
                new Row("Accent color", "The color of selected controls and highlights.",
                        new ColorWheelControl(() -> look.customAccent, v -> { look.customAccent = v; HubLook.save(); }), () -> look.accentMode == HubLook.AccentMode.CUSTOM),
                new Row("Corner radius", "Square or rounded window corners.",
                        new SliderControl(0, 24, 1, () -> look.cornerRadius, v -> { look.cornerRadius = (float)v; HubLook.save(); }, v -> Math.round(v) + " px")),
                new Row("Window size", "Applies to the hub and lab windows, within the available screen space.",
                        new SliderControl(0.6, 1.3, 0.05, () -> look.windowScale, v -> { look.windowScale = (float) v; HubLook.save(); }, v -> Math.round(v * 100) + "%")),
                new Row("Outline strength", "Brightness of the window's outer edge.",
                        new SliderControl(0, 2, .05, () -> look.outlineStrength, v -> { look.outlineStrength = (float)v; HubLook.save(); }, v -> Math.round(v * 100) + "%")),
                new Row("Reset look", "Restore the default window appearance.", new ButtonControl("Reset look", false, () -> { look.reset(); HubLook.save(); }))));
        Section preferences = new Section("Interface preferences", List.of(
                new Row("Font shadows", "Drop shadows behind menu text and the enabled Interface's game text. Off by default.",
                        new ToggleControl(() -> dev.felle.visuals.uilab.GlassUi.settings().fontShadow, v -> {
                            dev.felle.visuals.uilab.GlassUi.settings().fontShadow = v; dev.felle.visuals.uilab.GlassUi.save();
                        })),
                new Row("Cosmetics per row", "Maximum tiles per row. Narrow windows fit fewer; the same controls are beside the player in Cosmetics.",
                        new SliderControl(2, 8, 1, () -> look.cosmeticsPerRow, v -> { look.cosmeticsPerRow = (int) Math.round(v); HubLook.save(); }, v -> String.valueOf(Math.round(v)))),
                new Row("Spin player preview", "Only the large character showing your equipped cosmetics. Off lets you drag that character sideways; library tiles keep their own views.",
                        new ToggleControl(() -> look.spinPreviews, v -> { look.setSpinPreviews(v); HubLook.save(); })),
                new Row("Reduced motion", "Nothing in FClient's menus slides, fades or glides; every change shows at once.",
                        new ToggleControl(() -> look.reducedMotion, v -> { look.reducedMotion = v; HubLook.save(); })),
                new Row("Opening animation", "Windows grow and fade in, and the menu fades out over the game when it closes. You have the controls back at once.",
                        new ToggleControl(() -> look.openingMotion, v -> { look.openingMotion = v; HubLook.save(); }), () -> !look.reducedMotion)));
        return new HubPage("settings", "Settings", "Appearance, main menu and cosmetics", Glass.ICON_GEAR, ACCENT, null,
                () -> !graphicsMessage.isEmpty() ? graphicsMessage : lunar ? "Running in Lunar Client · its own main menu is kept"
                        : m.customMenu ? "Main menu: " + m.theme.label + " · " + m.activeEffect().label.toLowerCase(Locale.ROOT) : "Vanilla main menu",
                List.of(appearance, preset, preferences, menu, background, scene, view, effects, cosmetics));
    }
}
