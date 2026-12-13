package dev.felle.visuals.ui;

import dev.felle.visuals.hdr.HdrSettings;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import java.util.List;
import java.util.Locale;

/** Display tuning for the world, before the hand and HUD. */
final class HdrPage {
    private HdrPage() {}
    static HubPage create() {
        var s = HdrSettings.CONFIG;
        return new HubPage("hdr", "HDR Tuning", "Control bright highlights", Glass.ICON_SKY, 0xB8D7FF,
            new ToggleControl(() -> s.enabled, v -> { s.enabled = v; HdrSettings.save(); }),
            () -> s.enabled ? "World highlight tuning on" : "HDR tuning off", List.of(
                new Section("Display tuning",
                    new Row("Exposure", "Overall world brightness. Lower this if bright areas overwhelm the image.", new SliderControl(.4, 1.4, .01, () -> s.exposure, v -> { s.exposure = (float)v; HdrSettings.save(); }, v -> String.format(Locale.ROOT,"%.2fx",v))),
                    new Row("Highlight control", "Gently compress bright colours to reduce harsh whites.", new SliderControl(0, 1, .01, () -> s.highlights, v -> { s.highlights = (float)v; HdrSettings.save(); }, v -> Math.round(v*100)+"%")),
                    new Row("Bloom reduction", "Reduce the mod's bloom independently of scene brightness.", new SliderControl(0, 1, .01, () -> s.bloomReduction, v -> { s.bloomReduction = (float)v; HdrSettings.save(); }, v -> Math.round(v*100)+"%")))));
    }
}
