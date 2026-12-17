package dev.felle.visuals.ui;

import dev.felle.visuals.audio.SoundEqConfig;
import dev.felle.visuals.audio.SoundEqEngine;
import dev.felle.visuals.audio.SoundEqMath;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.ButtonControl;
import dev.felle.visuals.ui.control.PresetCards;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Simple Sound Equalizer & Bass Boost hub page backed by OpenAL Soft EFX. */
final class SoundEqPage {
    private static final int ACCENT = 0xFF9E6B;
    /** Kept off by default so the menu stays minimal unless the player wants individual band sliders. */
    private static boolean showBands;

    private SoundEqPage() {}

    static HubPage create() {
        SoundEqConfig c = SoundEqEngine.CONFIG;
        return new HubPage("sound_eq", "Sound Equalizer", "Bass boost and equalizer for game sounds and menu videos",
                Glass.ICON_MUSIC, ACCENT,
                new ToggleControl(() -> c.enabled, v -> { c.enabled = v; SoundEqEngine.save(); }),
                SoundEqEngine::statusLine, () -> sections(c));
    }

    private static List<Section> sections(SoundEqConfig c) {
        List<Row> bandRows = new ArrayList<>();
        for (int i = 0; i < SoundEqMath.BAND_COUNT; i++) {
            int band = i;
            SoundEqMath.Band info = SoundEqMath.BANDS[i];
            bandRows.add(new Row(info.name(), "Gain for " + info.name() + " (-18 to +18 dB).",
                    new SliderControl(SoundEqMath.MIN_DB, SoundEqMath.MAX_DB, 0.5,
                            () -> c.gains[band],
                            v -> { c.gains[band] = (float) v; c.preset = "Custom"; SoundEqEngine.save(); },
                            SoundEqPage::signedDb)));
        }
        return List.of(
                        new Section("Presets",
                                new Row("", "Pick a starting sound profile. Changes apply live to game audio and menu videos.",
                                        new PresetCards<>(SoundEqConfig.presetNames(), name -> name, name -> Glass.ICON_MUSIC,
                                                () -> SoundEqConfig.PRESETS.containsKey(c.preset) ? c.preset : null,
                                                name -> { c.applyPreset(name); SoundEqEngine.save(); }))),
                        new Section("Tone",
                                new Row("Bass boost", "Extra sub-bass and bass punch (0 to +24 dB).",
                                        new SliderControl(0, 24, 1, () -> c.bassBoost,
                                                v -> { c.bassBoost = (float) v; SoundEqEngine.save(); },
                                                v -> v <= 0.05 ? "Off" : String.format(Locale.ROOT, "+%.0f dB", v))),
                                new Row("Treble", "Brightness and presence (-12 to +18 dB).",
                                        new SliderControl(-12, 18, 1, () -> c.trebleBoost,
                                                v -> { c.trebleBoost = (float) v; SoundEqEngine.save(); },
                                                SoundEqPage::wholeDb)),
                                new Row("Preamp", "Pulls overall level down so heavy bass boosts stay clean.",
                                        new SliderControl(-24, 0, 1, () -> c.preamp,
                                                v -> { c.preamp = (float) v; SoundEqEngine.save(); },
                                                SoundEqPage::wholeDb)),
                                new Row("Limiter", "Keeps loud boosts from clipping.",
                                        new ToggleControl(() -> c.limiter, v -> { c.limiter = v; SoundEqEngine.save(); })),
                                new Row("Reset", "Set every band and boost back to flat.",
                                        new ButtonControl("Reset to flat", false, () -> { c.reset(); SoundEqEngine.save(); }))),
                        new Section("Fine bands", new ToggleControl(() -> showBands, v -> showBands = v), () -> showBands, bandRows));
    }

    private static String wholeDb(double v) {
        int n = (int) Math.round(v);
        return (n > 0 ? "+" : "") + n + " dB";
    }

    private static String signedDb(double v) {
        if (Math.abs(v) < 0.05) return "0.0 dB";
        return String.format(Locale.ROOT, "%+.1f dB", v);
    }
}
