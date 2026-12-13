package dev.felle.visuals.ui;

import com.google.gson.JsonObject;
import dev.felle.visuals.theme.SettingsLayer;
import dev.felle.visuals.ui.control.ToggleControl;
import java.util.List;

/** A one-click look shown as a switch: on applies it over your settings, off restores what it replaced. */
final class PresetToggle {
    private JsonObject before, applied;

    private PresetToggle() {}

    static ToggleControl of(Object settings, List<String> fields, Runnable apply) {
        PresetToggle state = new PresetToggle();
        return new ToggleControl(() -> state.before != null, on -> state.set(on, settings, fields, apply));
    }

    private void set(boolean on, Object settings, List<String> fields, Runnable apply) {
        if (on) {
            before = SettingsLayer.capture(settings, fields);
            apply.run();
            applied = SettingsLayer.capture(settings, fields);
        } else {
            SettingsLayer.restore(settings, before, applied);
            before = applied = null;
        }
    }
}
