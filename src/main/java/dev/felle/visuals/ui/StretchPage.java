package dev.felle.visuals.ui;

import dev.felle.visuals.stretch.Stretch;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.PresetCards;
import dev.felle.visuals.ui.lab.InfoControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import java.util.ArrayList;
import java.util.List;

/** Stretched resolution: pick a width, the height stays your screen's, in any window mode. */
final class StretchPage {
    private static final String NATIVE = "Native";

    private StretchPage() {}

    static HubPage create() {
        Stretch.refreshNative();
        var c = Stretch.CONFIG;
        List<String> names = new ArrayList<>();
        for (Stretch.Preset preset : Stretch.PRESETS) names.add(preset.name());
        names.add(NATIVE);
        return new HubPage("stretch", "Stretch Resolution", "Stretched resolution in any window mode", Glass.ICON_MONITOR, 0x8FD0FF,
                new ToggleControl(() -> c.enabled, v -> { c.enabled = v; Stretch.save(); }),
                () -> (c.enabled ? "On: " + resolution(Stretch.width()) : "Off") + " · Native " + Stretch.nativeWidth() + " x " + Stretch.nativeHeight(),
                () -> List.of(new Section("Aspect ratio presets",
                        new Row("", "Choose the width relative to your screen's native height.",
                                new PresetCards<>(names, n -> n, n -> n.equals(NATIVE) ? Glass.ICON_HOME : Glass.ICON_MONITOR,
                                        () -> Stretch.width() == Stretch.nativeWidth() ? NATIVE : Stretch.preset() == null ? null : Stretch.preset().name(), StretchPage::pick))),
                        new Section("Stretch controls",
                        new Row("Width", "Height stays your native or fullscreen resolution; only the width changes. Lower is more stretched.",
                                new SliderControl(Stretch.minWidth(), Stretch.nativeWidth(), 10, Stretch::width, v -> { c.width = (int) Math.round(v); Stretch.save(); }, v -> resolution((int) Math.round(v))))),
                        new Section("Resolution",
                                new Row("Target", "Reference resolution for the configured stretch ratio.",
                                        new InfoControl(() -> resolution(Stretch.width()))),
                                new Row("Native", "Your display's native resolution.",
                                        new InfoControl(() -> resolution(Stretch.nativeWidth())))),
                ShareRows.section(dev.felle.visuals.share.SharedLook.STRETCH)));
    }

    private static void pick(String name) {
        if (name.equals(NATIVE)) {
            Stretch.CONFIG.width = Stretch.nativeWidth();
            Stretch.save();
            return;
        }
        for (Stretch.Preset preset : Stretch.PRESETS) if (preset.name().equals(name)) { Stretch.CONFIG.width = Stretch.presetWidth(preset); Stretch.save(); }
    }

    private static String resolution(int width) { return width + " x " + Stretch.nativeHeight(); }
}
