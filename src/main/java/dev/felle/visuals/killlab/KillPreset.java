package dev.felle.visuals.killlab;

/** One death animation: a body motion, two effects, two colours, amount, speed, a sound. */
public final class KillPreset {
    public String name = "Custom";
    public DeathMotion motion = DeathMotion.VANILLA;
    public DeathEffect effectA = DeathEffect.NONE, effectB = DeathEffect.NONE;
    public int colorA = 0x7FE0FF, colorB = 0xFFFFFF;
    public float amount = 1f, speed = 1f;
    public DeathSound sound = DeathSound.NONE;
    public boolean hideVanillaPoof = true;
    transient boolean builtIn;

    public KillPreset() {}

    KillPreset(String name, DeathMotion motion, DeathEffect a, DeathEffect b, int colorA, int colorB, DeathSound sound) {
        this.name = name; this.motion = motion; effectA = a; effectB = b; this.colorA = colorA; this.colorB = colorB; this.sound = sound;
        builtIn = true;
        hideVanillaPoof = motion != DeathMotion.VANILLA || a != DeathEffect.NONE;
    }

    public boolean builtIn() { return builtIn; }
    /** "Vanilla" changes nothing at all. */
    public boolean isVanilla() { return motion == DeathMotion.VANILLA && effectA == DeathEffect.NONE && effectB == DeathEffect.NONE && sound == DeathSound.NONE; }

    public KillPreset copy(String newName) {
        KillPreset p = new KillPreset();
        p.name = newName; p.motion = motion; p.effectA = effectA; p.effectB = effectB; p.colorA = colorA; p.colorB = colorB;
        p.amount = amount; p.speed = speed; p.sound = sound; p.hideVanillaPoof = hideVanillaPoof;
        return p;
    }

    void normalize() {
        if (name == null || name.isBlank()) name = "Custom";
        if (name.length() > 32) name = name.substring(0, 32);
        if (motion == null) motion = DeathMotion.VANILLA;
        if (effectA == null) effectA = DeathEffect.NONE;
        if (effectB == null) effectB = DeathEffect.NONE;
        if (sound == null) sound = DeathSound.NONE;
        colorA &= 0xFFFFFF; colorB &= 0xFFFFFF;
        amount = Float.isFinite(amount) ? Math.clamp(amount, 0.25f, 2f) : 1f;
        speed = Float.isFinite(speed) ? Math.clamp(speed, 0.5f, 2f) : 1f;
    }
}
