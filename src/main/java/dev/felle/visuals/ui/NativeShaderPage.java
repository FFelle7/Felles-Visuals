package dev.felle.visuals.ui;

import dev.felle.visuals.FellesVisualsClient;
import dev.felle.visuals.lighting.ShadowQuality;
import dev.felle.visuals.lighting.ShadowSwitch;
import dev.felle.visuals.lighting.SunShadows;
import dev.felle.visuals.nativeshader.NativeShaderProfile;
import dev.felle.visuals.nativeshader.NativeShaderProfile.Preset;
import dev.felle.visuals.nativeshader.NativeShaders;
import dev.felle.visuals.ui.HubPage.Row;
import dev.felle.visuals.ui.HubPage.Section;
import dev.felle.visuals.ui.control.SegmentedControl;
import dev.felle.visuals.ui.control.SliderControl;
import dev.felle.visuals.ui.control.ToggleControl;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/** FClient Shaders: a preset first, then the few things worth changing. */
final class NativeShaderPage {
    private NativeShaderPage() {}

    static HubPage create() {
        NativeShaderProfile p = NativeShaders.PROFILE;
        var shadows = new ShadowSwitch(p, FellesVisualsClient.settings());
        return new HubPage("shaders", "FClient Shaders", "Light, shadows, water and air without Iris", Glass.ICON_SKY, 0xFFC98A,
            toggle(p::enabled, p::enable), () -> status(p, shadows), () -> List.of(
                new Section("Preset",
                    new Row("Look", "Lite only recolours light and water. Balanced adds shadows, contact shade and air. Rich adds sun rays and finer detail. Ultra is the full shader pack look.",
                        new SegmentedControl<>(List.of(Preset.values()), preset -> preset.label, () -> p.preset, v -> { p.choose(v); NativeShaders.changed(); }))),
                Section.switched("Better Shadows", shadows::on, set(shadows::set),
                    new Row("Shadow quality", "Resolution and distance of sunlight shadows. They also work with the look above set to Off.",
                        new SegmentedControl<>(List.of(ShadowQuality.values()), q -> q.label, shadows::quality, v -> { shadows.quality(v); NativeShaders.changed(); }))),
                Section.switched("Lighting", () -> p.lighting, set(v -> p.lighting = v),
                    new Row("Lighting warmth", "How golden sunrise, sunset and lamps look.", percent(() -> p.warmth, v -> p.warmth = (float) v)),
                    new Row("Cool shade", "How much blue skylight fills the shadows.", percent(() -> p.coolShade, v -> p.coolShade = (float) v)),
                    new Row("Sunlit leaves", "Leaves and grass glow softly with the sun behind them. Needs sun shadows.", toggle(() -> p.foliage, v -> p.foliage = v)),
                    new Row("Vivid light", "Stronger golden hours, deeper blue shade, indigo nights and a burning horizon at sunset.", toggle(() -> p.deepLight, v -> p.deepLight = v))),
                new Section("Wind",
                    new Row("Swaying plants", "Leaves, grass and flowers move gently, and their shadows with them. Needs Better Shadows.", toggle(() -> p.sway, v -> p.sway = v))),
                Section.switched("Contact shade", () -> p.contactShade, set(v -> p.contactShade = v),
                    new Row("Shade strength", "Soft darkening where blocks meet.", percent(() -> p.contactStrength, v -> p.contactStrength = (float) v)),
                    new Row("Fine detail", "Read twice as many samples for smoother corners.", toggle(() -> p.fineContact, v -> p.fineContact = v)),
                    new Row("Deep crevices", "Wider and darker shade in corners, under trees and at the foot of grass.", toggle(() -> p.deepContact, v -> p.deepContact = v))),
                new Section("Lamps",
                    new Row("Warm lamps", "Torches, lanterns and lava light their surroundings amber.", toggle(() -> p.blockLight, v -> p.blockLight = v)),
                    new Row("Held light", "A torch or lantern in your hand lights what is near you.", toggle(() -> p.handLight, v -> p.handLight = v)),
                    new Row("Cool lamps", "Soul fire and sculk tint nearby blocks blue.", toggle(() -> p.coolLights, v -> p.coolLights = v))),
                Section.switched("Atmosphere", () -> p.atmosphere, set(v -> p.atmosphere = v),
                    new Row("Haze", "Distant land fades towards the colour of the horizon.", percent(() -> p.haze, v -> p.haze = (float) v)),
                    new Row("Sun rays", "Light streams past hills and trees when you face the sun.", toggle(() -> p.sunRays, v -> p.sunRays = v)),
                    new Row("Volumetric light", "Real shafts of sunlit air between trees and hills, in every direction. Needs sun rays and Better Shadows.", toggle(() -> p.volumetric, v -> p.volumetric = v))),
                Section.switched("Water", () -> p.water, set(v -> p.water = v),
                    new Row("Reflection", "How strongly water mirrors the sky and sun.", percent(() -> p.reflection, v -> p.reflection = (float) v)),
                    new Row("Shore foam", "A soft bright line where water meets land.", toggle(() -> p.foam, v -> p.foam = v)),
                    new Row("Scene reflections", "Hills, trees and buildings mirror in the water too. The sky fills in where the screen ends.", toggle(() -> p.ssr, v -> p.ssr = v))),
                new Section("Picture",
                    new Row("Bloom", "Glow around fire, lava and the sun.", percent(() -> p.bloom, v -> p.bloom = (float) v)),
                    new Row("Wide glow", "A second, much softer glow around the brightest things. Needs bloom.", toggle(() -> p.wideBloom, v -> p.wideBloom = v)),
                    new Row("Exposure", "Brightness of the finished world image.",
                        new SliderControl(0.6, 1.4, 0.01, () -> p.exposure, v -> { p.exposure = (float) v; NativeShaders.changed(); }, v -> String.format(Locale.ROOT, "%.2f×", v))),
                    new Row("Soft highlights", "Bright areas keep their colour instead of turning flat white.", toggle(() -> p.toneMapping, v -> p.toneMapping = v)),
                    new Row("Film look", "The contrast curve of film. Needs soft highlights.", toggle(() -> p.filmic, v -> p.filmic = v)))));
    }

    /** Shadows can run without a look, and then they are what there is to report. */
    private static String status(NativeShaderProfile p, ShadowSwitch shadows) {
        return !p.enabled() && shadows.on() ? SunShadows.status() : NativeShaders.status();
    }

    private static Consumer<Boolean> set(Consumer<Boolean> change) { return v -> { change.accept(v); NativeShaders.changed(); }; }

    private static ToggleControl toggle(BooleanSupplier get, Consumer<Boolean> change) { return new ToggleControl(get, set(change)); }

    private static SliderControl percent(DoubleSupplier get, DoubleConsumer change) {
        return new SliderControl(0, 1, 0.01, get, v -> { change.accept(v); NativeShaders.changed(); }, v -> Math.round(v * 100) + "%");
    }
}
