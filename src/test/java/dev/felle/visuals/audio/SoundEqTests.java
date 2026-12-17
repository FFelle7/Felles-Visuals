package dev.felle.visuals.audio;

import java.nio.file.Files;
import java.nio.file.Path;

/** Math, preset, clamping, and JSON persistence checks for the Sound Equalizer module. */
public final class SoundEqTests {
    public static void main(String[] args) throws Exception {
        // Math checks
        assert SoundEqMath.clampDb(99f) == SoundEqMath.MAX_DB : "max clamp";
        assert SoundEqMath.clampDb(-99f) == SoundEqMath.MIN_DB : "min clamp";
        assert SoundEqMath.clampDb(Float.NaN) == 0f : "NaN clamp";
        assert Math.abs(SoundEqMath.dbToLinear(0f) - 1f) < 1e-5f : "0 dB is unity";
        assert Math.abs(SoundEqMath.dbToLinear(6.0206f) - 2f) < 1e-3f : "+6 dB is ~2x";

        SoundEqConfig flat = new SoundEqConfig();
        flat.reset();
        assert SoundEqMath.isFlat(flat) : "Reset preset is flat";
        assert !SoundEqMath.stageActive(SoundEqMath.effectiveGains(flat), 0) : "Stage 0 skipped when flat";
        assert !SoundEqMath.stageActive(SoundEqMath.effectiveGains(flat), 1) : "Stage 1 skipped when flat";

        float[] neutral = SoundEqMath.effectiveGains(flat);
        assert !SoundEqMath.needsStage(neutral, 0, 0f, false) : "flat bypass";
        assert !SoundEqMath.needsStage(neutral, 0, -0.01f, false) : "tiny cuts stay in the flat tolerance";
        assert SoundEqMath.needsStage(neutral, 0, -6f, false) : "preamp-only attenuation needs a slot";
        assert !SoundEqMath.needsStage(neutral, 1, -6f, false) : "one neutral slot suffices";
        assert !SoundEqMath.needsStage(neutral, 0, -6f, true) : "the limiter can carry the attenuation";
        neutral[1] = 3f;
        assert !SoundEqMath.needsStage(neutral, 0, -6f, false) : "stage B already carries the preamp";
        assert SoundEqMath.needsStage(neutral, 1, -6f, false) : "stage B retained";

        // Bass boost macro distributes across sub-bass (0.75) and bass (0.50) and clamps at +18 dB per band.
        flat.bassBoost = 12f;
        float[] boosted = SoundEqMath.effectiveGains(flat);
        assert Math.abs(boosted[0] - 9f) < 1e-4f : "Sub-bass gets 75% of bass boost";
        assert Math.abs(boosted[1] - 6f) < 1e-4f : "Bass gets 50% of bass boost";
        assert !SoundEqMath.isFlat(flat) : "Bass boost makes EQ active";

        // Presets exist and sanitize cleanly.
        assert SoundEqConfig.PRESETS.containsKey("Bass Boost") && SoundEqConfig.PRESETS.containsKey("Super Bass");
        SoundEqConfig cfg = new SoundEqConfig();
        cfg.applyPreset("Super Bass");
        assert cfg.preset.equals("Super Bass") && cfg.gains[0] == 14f && cfg.preamp == -8f;

        // Sanitize recovers malformed ranges and short arrays.
        cfg.bassBoost = 50f;
        cfg.trebleBoost = -40f;
        cfg.preamp = 10f;
        cfg.gains = new float[] {99f, Float.NaN};
        cfg.sanitize();
        assert cfg.bassBoost == 24f && cfg.trebleBoost == -12f && cfg.preamp == 0f;
        assert cfg.gains.length == SoundEqMath.BAND_COUNT && cfg.gains[0] == 18f && cfg.gains[1] == 0f;

        // Save and load round-trip.
        Path file = Files.createTempFile(Path.of("build"), "sound-eq-", ".json");
        try {
            cfg.enabled = true;
            cfg.limiter = false;
            cfg.applyPreset("V-Shape");
            cfg.bassBoost = 6f;
            cfg.save(file);
            SoundEqConfig loaded = SoundEqConfig.load(file);
            assert loaded.enabled && !loaded.limiter && loaded.preset.equals("V-Shape") && loaded.bassBoost == 6f;
            assert loaded.gains[0] == 6f && loaded.gains[6] == 5f;

            Files.writeString(file, "{bad json");
            SoundEqConfig fallback = SoundEqConfig.load(file);
            assert !fallback.enabled && fallback.gains.length == SoundEqMath.BAND_COUNT;
        } finally {
            Files.deleteIfExists(file);
        }
        menuAudio();
        System.out.println("Sound Equalizer: math, presets, clamping and persistence passed");
    }

    private static void menuAudio() {
        var config = new SoundEqConfig();
        var eq = new MenuEqualizer();
        byte[] tone = new byte[44100 * 4];
        for (int i = 0; i < tone.length; i += 4) {
            short sample = (short)(800 * Math.sin(2 * Math.PI * 60 * i / (44100*4)));
            tone[i] = (byte)sample;
            tone[i+1] = (byte)(sample >> 8);
        }
        byte[] original = tone.clone();
        eq.configure(config);
        eq.apply(tone, tone.length);
        assert java.util.Arrays.equals(tone, original) : "Disabled EQ must be bit exact";
        config.enabled = true;
        config.bassBoost = 10;
        config.preamp = 0;
        eq.configure(config);
        eq.apply(tone, tone.length);
        int peak = 0;
        for (int i = 0; i < tone.length; i += 4) {
            peak = Math.max(peak, Math.abs((short)((tone[i]&255) | tone[i+1]<<8)));
            assert tone[i+2] == 0 && tone[i+3] == 0 : "Stereo bleed";
        }
        assert peak > 1600 : "No bass gain";
        eq.configure(config);
        for (int i = 0; i < original.length; i += 2048) {
            byte[] block = java.util.Arrays.copyOfRange(original, i, Math.min(i+2048, original.length));
            eq.apply(block, block.length);
            for (int j = 0; j < block.length; j++)
                assert tone[i+j] == block[j] : "Filter reset at block boundary";
        }
    }
}
