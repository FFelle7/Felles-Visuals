package dev.felle.visuals.audio;

import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.sounds.SoundEngine;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;
import org.lwjgl.openal.SOFTEffectTarget;
import org.lwjgl.system.MemoryStack;

/**
 * Real-time sound equalizer running on OpenAL Soft's EFX extension (two chained 4-band equalizer stages
 * plus an optional anti-clip compressor). Off or flat leaves the direct vanilla path untouched.
 */
public final class SoundEqEngine {
    private static final Logger LOGGER = Logger.getLogger("FellesVisuals");
    private static final Path CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals-eq.json");
    private static final boolean FELLES_AUDIO_LOADED = FabricLoader.getInstance().isModLoaded("fellesaudio");

    public static final SoundEqConfig CONFIG = SoundEqConfig.load(CONFIG_FILE);
    private static final AtomicInteger REVISION = new AtomicInteger(0);

    private static final Object LOCK = new Object();
    private static volatile SoundEngine soundEngine;
    private static volatile boolean efx;
    private static volatile boolean targets;
    private static volatile String status = FELLES_AUDIO_LOADED ? "Handled by FellesAudio" : "Waiting for sound engine";

    private record EqStage(float lowGain, float lowCutoff, float mid1Gain, float mid1Center, float mid1Width,
                           float mid2Gain, float mid2Center, float mid2Width, float highGain, float highCutoff) {}

    private record Plan(boolean enabled, EqStage stageA, EqStage stageB, float preampLinear, boolean limiter) {
        static final Plan DISABLED = new Plan(false, null, null, 1f, false);

        static Plan build(SoundEqConfig config) {
            if (!config.enabled || FELLES_AUDIO_LOADED) return DISABLED;
            float[] g = SoundEqMath.effectiveGains(config);
            EqStage a = stage(g, 0, config);
            EqStage b = stage(g, 1, config);
            boolean anyEq = a != null || b != null || Math.abs(config.preamp) >= SoundEqMath.FLAT_EPSILON_DB;
            if (!anyEq) return DISABLED;
            return new Plan(true, a, b, SoundEqMath.dbToLinear(Math.min(0f, config.preamp)), config.limiter);
        }

        private static EqStage stage(float[] gains, int stageIndex, SoundEqConfig config) {
            if (!SoundEqMath.needsStage(gains, stageIndex, config.preamp, config.limiter)) return null;
            float[] gain = new float[4], freq = new float[4], width = new float[4];
            for (int i = 0; i < SoundEqMath.BAND_COUNT; i++) {
                SoundEqMath.Band band = SoundEqMath.BANDS[i];
                if (band.stage() != stageIndex) continue;
                gain[band.param()] = SoundEqMath.dbToLinear(gains[i]);
                freq[band.param()] = band.defaultFreq();
                width[band.param()] = SoundEqMath.DEFAULT_WIDTH;
            }
            return new EqStage(gain[0], freq[0], gain[1], freq[1], width[1], gain[2], freq[2], width[2], gain[3], freq[3]);
        }
    }

    private static final class Stage {
        final int type;
        int slot;
        int effect;
        boolean attached;

        Stage(int type) { this.type = type; }

        boolean ensure() {
            if (slot != 0) return true;
            AL10.alGetError();
            effect = EXTEfx.alGenEffects();
            EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, type);
            slot = EXTEfx.alGenAuxiliaryEffectSlots();
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                slot = 0;
                effect = 0;
                return false;
            }
            EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_AUXILIARY_SEND_AUTO, AL10.AL_FALSE);
            return true;
        }

        void attach() {
            EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
            attached = true;
        }

        void detach() {
            if (slot == 0) return;
            if (attached) EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, EXTEfx.AL_EFFECT_NULL);
            attached = false;
            if (targets) EXTEfx.alAuxiliaryEffectSloti(slot, SOFTEffectTarget.AL_EFFECTSLOT_TARGET_SOFT, EXTEfx.AL_EFFECTSLOT_NULL);
        }

        void target(int targetSlot) {
            if (targets) EXTEfx.alAuxiliaryEffectSloti(slot, SOFTEffectTarget.AL_EFFECTSLOT_TARGET_SOFT, targetSlot);
        }

        void gain(float gain) {
            EXTEfx.alAuxiliaryEffectSlotf(slot, EXTEfx.AL_EFFECTSLOT_GAIN, Math.max(0f, Math.min(1f, gain)));
        }
    }

    private static Stage eqA, eqB, compressor;
    private static int muteFilter;
    private static int headSlot;
    private static final Set<Integer> SOURCES = ConcurrentHashMap.newKeySet();
    private static int lastAppliedRevision = -1;

    private SoundEqEngine() {}

    public static void save() {
        CONFIG.sanitize();
        CONFIG.save(CONFIG_FILE);
        REVISION.incrementAndGet();
    }

    /** Acquire slider changes before copying settings on the menu audio thread. */
    public static int revision() { return REVISION.get(); }

    public static void changed() {
        CONFIG.sanitize();
        REVISION.incrementAndGet();
    }

    public static boolean externalAudioActive() {
        return FELLES_AUDIO_LOADED;
    }

    public static String statusLine() {
        if (FELLES_AUDIO_LOADED) return "Handled by FellesAudio (both mods installed)";
        if (!CONFIG.enabled) return "Off · vanilla sound";
        if (!efx) return status;
        if (SoundEqMath.isFlat(CONFIG)) return "On · Flat (direct path)";
        StringBuilder sb = new StringBuilder("On · ").append(CONFIG.preset);
        if (CONFIG.bassBoost > 0.05f) sb.append(" · +").append(Math.round(CONFIG.bassBoost)).append(" dB bass");
        if (Math.abs(CONFIG.trebleBoost) > 0.05f) {
            sb.append(" · ").append(CONFIG.trebleBoost > 0 ? "+" : "").append(Math.round(CONFIG.trebleBoost)).append(" dB treble");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ OpenAL hooks

    public static void captureEngine(SoundEngine engine) {
        soundEngine = engine;
    }

    /** Ensures OpenAL Soft allocates at least one auxiliary send for the equalizer. */
    public static IntBuffer extendAttributes(MemoryStack stack, IntBuffer vanilla) {
        if (FELLES_AUDIO_LOADED) return vanilla;
        IntBuffer out = stack.callocInt(vanilla.remaining() + 4);
        boolean hasSends = false;
        for (int i = vanilla.position(); i + 1 < vanilla.limit(); i += 2) {
            int key = vanilla.get(i);
            if (key == 0) break;
            int value = vanilla.get(i + 1);
            if (key == EXTEfx.ALC_MAX_AUXILIARY_SENDS) {
                hasSends = true;
                value = Math.max(value, 2);
            }
            out.put(key).put(value);
        }
        if (!hasSends) out.put(EXTEfx.ALC_MAX_AUXILIARY_SENDS).put(2);
        out.put(0);
        return out.flip();
    }

    public static void onContextCreated(long device) {
        if (FELLES_AUDIO_LOADED) return;
        synchronized (LOCK) {
            resetState();
            try {
                AL10.alGetError();
                efx = ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX");
                if (!efx) {
                    status = "Audio device has no EFX support";
                    return;
                }
                int sends = ALC10.alcGetInteger(device, EXTEfx.ALC_MAX_AUXILIARY_SENDS);
                targets = AL10.alIsExtensionPresent("AL_SOFT_effect_target");
                muteFilter = EXTEfx.alGenFilters();
                EXTEfx.alFilteri(muteFilter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
                EXTEfx.alFilterf(muteFilter, EXTEfx.AL_LOWPASS_GAIN, 0f);
                EXTEfx.alFilterf(muteFilter, EXTEfx.AL_LOWPASS_GAINHF, 0f);
                if (AL10.alGetError() != AL10.AL_NO_ERROR || sends < 1) {
                    efx = false;
                    status = "EFX could not be initialised on this device";
                    return;
                }
                status = targets ? "EFX ready (8-band)" : "EFX ready (single-stage)";
                applyLocked(Plan.build(CONFIG));
                lastAppliedRevision = REVISION.get();
            } catch (Throwable error) {
                efx = false;
                status = "EFX unavailable";
                LOGGER.log(Level.WARNING, "FellesVisuals Sound EQ init failed", error);
            }
        }
    }

    public static void onContextDestroyed() {
        if (FELLES_AUDIO_LOADED) return;
        synchronized (LOCK) {
            resetState();
            status = "Sound engine restarting";
        }
    }

    private static void resetState() {
        efx = false;
        targets = false;
        eqA = eqB = compressor = null;
        muteFilter = 0;
        headSlot = 0;
        SOURCES.clear();
    }

    /** Client tick: pushes slider changes to the OpenAL sound thread at up to 20 Hz. */
    public static void tick() {
        if (FELLES_AUDIO_LOADED || !efx) return;
        int rev = REVISION.get();
        if (rev == lastAppliedRevision) return;
        SoundEngine engine = soundEngine;
        if (!(engine instanceof SoundEngineAccess access) || !access.fv$loaded()) return;
        lastAppliedRevision = rev;
        Plan plan = Plan.build(CONFIG);
        access.fv$executor().execute(() -> {
            synchronized (LOCK) {
                try {
                    applyLocked(plan);
                } catch (Throwable error) {
                    LOGGER.log(Level.WARNING, "FellesVisuals Sound EQ update failed", error);
                }
            }
        });
    }

    public static void routeNew(int source) {
        if (FELLES_AUDIO_LOADED || source == 0) return;
        synchronized (LOCK) {
            if (!efx) return;
            // Track live channels for a later enable, leaving their filters alone while bypassed.
            SOURCES.add(source);
            if (headSlot != 0) applyRoute(source);
        }
    }

    public static void onSourceDestroyed(int source) {
        SOURCES.remove(source);
    }

    // ------------------------------------------------------------------ EFX graph

    private static void applyLocked(Plan plan) {
        if (!efx || !plan.enabled() && headSlot == 0) return;
        AL10.alGetError();
        Set<Stage> used = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Stage> chain = new ArrayList<>();
        if (plan.enabled()) {
            if (plan.stageA() != null) {
                if (eqA == null) eqA = new Stage(EXTEfx.AL_EFFECT_EQUALIZER);
                addEq(chain, eqA, plan.stageA());
            }
            if (plan.stageB() != null) {
                if (eqB == null) eqB = new Stage(EXTEfx.AL_EFFECT_EQUALIZER);
                addEq(chain, eqB, plan.stageB());
            }
            if (plan.limiter()) {
                if (compressor == null) compressor = new Stage(EXTEfx.AL_EFFECT_COMPRESSOR);
                if (compressor.ensure()) {
                    EXTEfx.alEffecti(compressor.effect, EXTEfx.AL_COMPRESSOR_ONOFF, AL10.AL_TRUE);
                    compressor.attach();
                    chain.add(compressor);
                }
            }
        }
        if (!targets && chain.size() > 1) chain = new ArrayList<>(chain.subList(0, 1));
        for (int i = 0; i < chain.size(); i++) {
            Stage stage = chain.get(i);
            stage.target(i + 1 < chain.size() ? chain.get(i + 1).slot : 0);
            stage.gain(i == 0 ? plan.preampLinear() : 1f);
            used.add(stage);
        }
        headSlot = chain.isEmpty() ? 0 : chain.get(0).slot;
        rerouteAll();
        for (Stage stage : new Stage[] {eqA, eqB, compressor}) {
            if (stage != null && !used.contains(stage)) stage.detach();
        }
        AL10.alGetError();
    }

    private static void addEq(List<Stage> chain, Stage stage, EqStage params) {
        if (!stage.ensure()) return;
        int e = stage.effect;
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_LOW_GAIN, eqGain(params.lowGain()));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_LOW_CUTOFF, clamp(params.lowCutoff(), 50f, 800f));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID1_GAIN, eqGain(params.mid1Gain()));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID1_CENTER, clamp(params.mid1Center(), 200f, 3000f));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID1_WIDTH, clamp(params.mid1Width(), 0.01f, 1f));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID2_GAIN, eqGain(params.mid2Gain()));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID2_CENTER, clamp(params.mid2Center(), 1000f, 8000f));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_MID2_WIDTH, clamp(params.mid2Width(), 0.01f, 1f));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_HIGH_GAIN, eqGain(params.highGain()));
        EXTEfx.alEffectf(e, EXTEfx.AL_EQUALIZER_HIGH_CUTOFF, clamp(params.highCutoff(), 4000f, 16000f));
        stage.attach();
        chain.add(stage);
    }

    private static void rerouteAll() {
        for (Integer source : SOURCES) {
            AL10.alGetError();
            applyRoute(source);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) SOURCES.remove(source);
        }
    }

    private static void applyRoute(int source) {
        if (headSlot != 0) {
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, muteFilter);
            AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, headSlot, 0, EXTEfx.AL_FILTER_NULL);
            AL10.alSourcef(source, EXTEfx.AL_ROOM_ROLLOFF_FACTOR, 1f);
        } else {
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
            AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
        }
    }

    private static float eqGain(float linear) {
        return clamp(linear, 0.126f, 7.943f);
    }

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
    }
}
