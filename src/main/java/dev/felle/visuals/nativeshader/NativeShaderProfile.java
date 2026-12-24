package dev.felle.visuals.nativeshader;

import dev.felle.visuals.lighting.ShadowQuality;

/** Everything a player can choose for FClient Shaders. Plain data: no game, GPU or file access. */
public final class NativeShaderProfile {
    public enum Preset {
        OFF("Off"), LITE("Lite"), BALANCED("Balanced"), RICH("Rich"), ULTRA("Ultra");
        public final String label;
        Preset(String label) { this.label = label; }
    }

    public Preset preset = Preset.OFF;
    /** What the main switch returns to. */
    public Preset last = Preset.BALANCED;

    public boolean shadows, lighting, foliage, contactShade, blockLight, handLight, coolLights, atmosphere, sunRays, toneMapping, water;
    public ShadowQuality shadowQuality = ShadowQuality.BALANCED;
    /** Contact shading reads twelve depth samples instead of six. */
    public boolean fineContact;
    /** The parts Ultra adds. Each works from any other preset too. */
    public boolean foam = true, ssr, volumetric, filmic, wideBloom, sway, deepLight, deepContact;
    public float warmth, coolShade, contactStrength, haze, bloom, exposure = 1f, reflection;

    public NativeShaderProfile() { values(Preset.BALANCED); }

    public boolean enabled() { return preset != Preset.OFF; }

    /** Off keeps the player's adjustments. Any other preset starts from its own values. */
    public void choose(Preset next) {
        if (next == null) next = Preset.OFF;
        if (next == Preset.OFF) {
            if (preset != Preset.OFF) last = preset;
        } else {
            values(next);
            last = next;
        }
        preset = next;
    }

    /** The main switch, which never discards adjustments. */
    public void enable(boolean on) {
        if (on == enabled()) return;
        if (on) preset = last;
        else { last = preset; preset = Preset.OFF; }
    }

    private void values(Preset from) {
        boolean passes = from != Preset.LITE, ultra = from == Preset.ULTRA, rich = from == Preset.RICH || ultra;
        lighting = foliage = blockLight = water = true;
        shadows = contactShade = handLight = coolLights = atmosphere = toneMapping = passes;
        sunRays = fineContact = rich;
        foam = true;
        ssr = volumetric = filmic = wideBloom = sway = deepLight = deepContact = ultra;
        shadowQuality = rich ? ShadowQuality.HIGH : passes ? ShadowQuality.BALANCED : ShadowQuality.FAST;
        warmth = ultra ? 1f : rich ? 0.90f : 0.75f;
        coolShade = ultra ? 0.90f : rich ? 0.75f : 0.60f;
        contactStrength = ultra ? 0.90f : rich ? 0.75f : 0.60f;
        haze = ultra ? 0.50f : rich ? 0.40f : 0.30f;
        bloom = ultra ? 0.55f : rich ? 0.45f : passes ? 0.30f : 0f;
        exposure = 1f;
        reflection = ultra ? 1f : rich ? 0.90f : passes ? 0.75f : 0.60f;
    }

    /** True once a value differs from the preset it started from. */
    public boolean adjusted() {
        if (!enabled()) return false;
        var plain = new NativeShaderProfile();
        plain.values(preset);
        return !sameValues(plain);
    }

    public boolean sameValues(NativeShaderProfile o) {
        return shadows == o.shadows && lighting == o.lighting && foliage == o.foliage && contactShade == o.contactShade
            && blockLight == o.blockLight && handLight == o.handLight && coolLights == o.coolLights && atmosphere == o.atmosphere
            && sunRays == o.sunRays && toneMapping == o.toneMapping && water == o.water && shadowQuality == o.shadowQuality
            && fineContact == o.fineContact && warmth == o.warmth && coolShade == o.coolShade && contactStrength == o.contactStrength
            && haze == o.haze && bloom == o.bloom && exposure == o.exposure && reflection == o.reflection
            && foam == o.foam && ssr == o.ssr && volumetric == o.volumetric && filmic == o.filmic && wideBloom == o.wideBloom
            && sway == o.sway && deepLight == o.deepLight && deepContact == o.deepContact;
    }

    /** Settings shown inside a group follow that group's switch, so nothing hidden keeps running. */
    public boolean rays() { return atmosphere && sunRays; }
    public boolean leaves() { return lighting && foliage; }
    /** The stronger sun, shade and night colours. */
    public boolean vivid() { return lighting && deepLight; }
    /** Shafts need the sun's shadow map. Without it the screen-space rays stand in. */
    public boolean shafts() { return rays() && volumetric && shadows; }
    public boolean wide() { return wideBloom && bloom > 0; }
    public boolean film() { return toneMapping && filmic; }
    /** The scene mirrored in water. */
    public boolean mirror() { return water && ssr && reflection > 0; }
    /** Leaves move in the same terrain shader that receives sunlight. */
    public boolean wind() { return sway && shadows; }

    /** Whether anything needs the full-screen passes. Lite never does. */
    public boolean post() {
        return contactShade && contactStrength > 0 || handLight || coolLights || atmosphere && haze > 0 || rays()
            || bloom > 0 || vivid() || toneMapping || exposure != 1f;
    }

    /** Peak that maps to full white. The picture arrives within 0..1 and only exposure and bloom go beyond, so little headroom keeps it vivid. */
    public float white() { return Math.max(1f, exposure) * (1f + 0.35f * bloom); }

    /** A hand-edited or damaged file falls back value by value. An unknown preset means Off. */
    public NativeShaderProfile normalize() {
        if (preset == null) preset = Preset.OFF;
        if (last == null || last == Preset.OFF) last = preset == Preset.OFF ? Preset.BALANCED : preset;
        if (shadowQuality == null) shadowQuality = ShadowQuality.BALANCED;
        warmth = bound(warmth, 0, 1, 0.6f);
        coolShade = bound(coolShade, 0, 1, 0.6f);
        contactStrength = bound(contactStrength, 0, 1, 0.6f);
        haze = bound(haze, 0, 1, 0.3f);
        bloom = bound(bloom, 0, 1, 0.3f);
        exposure = bound(exposure, 0.6f, 1.4f, 1f);
        reflection = bound(reflection, 0, 1, 0.75f);
        return this;
    }

    private static float bound(float value, float low, float high, float fallback) {
        return Float.isFinite(value) ? Math.clamp(value, low, high) : fallback;
    }
}
