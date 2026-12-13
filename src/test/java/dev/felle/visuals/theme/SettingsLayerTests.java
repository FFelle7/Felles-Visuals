package dev.felle.visuals.theme;

import java.util.List;

/** A preset taken off must hand back what it replaced, without undoing what the user changed in between. */
public final class SettingsLayerTests {
    public static final class Sample {
        public int weather = 1;
        public float clouds = 0.25f;
        public String style = "NATURAL";
        public boolean untouched = true;
    }

    private static final List<String> OWNED = List.of("weather", "clouds", "style");

    public static void main(String[] args) {
        restoresWhatThePresetReplaced();
        keepsWhatTheUserChanged();
        missingStateDoesNothing();
        System.out.println("SettingsLayerTests passed");
    }

    private static void restoresWhatThePresetReplaced() {
        Sample s = new Sample();
        var before = SettingsLayer.capture(s, OWNED);
        s.weather = 4; s.clouds = 0.9f; s.style = "SAKURA";
        var applied = SettingsLayer.capture(s, OWNED);
        SettingsLayer.restore(s, before, applied);
        require(s.weather == 1 && s.clouds == 0.25f && s.style.equals("NATURAL"), "Taking a preset off must restore every field it set");
    }

    private static void keepsWhatTheUserChanged() {
        Sample s = new Sample();
        var before = SettingsLayer.capture(s, OWNED);
        s.weather = 4; s.clouds = 0.9f;
        var applied = SettingsLayer.capture(s, OWNED);
        s.weather = 2;
        SettingsLayer.restore(s, before, applied);
        require(s.weather == 2, "A field the user changed under the preset must stay");
        require(s.clouds == 0.25f, "Other fields still come back");
    }

    private static void missingStateDoesNothing() {
        Sample s = new Sample();
        s.weather = 7;
        SettingsLayer.restore(s, null, null);
        require(s.weather == 7, "Older saved themes have no stored values");
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
