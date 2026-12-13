package dev.felle.visuals.killlab;

/** Optional sound on death; vanilla sound ids, played locally. */
public enum DeathSound {
    NONE("None", null),
    SOUL("Soul", "particle.soul_escape"),
    GLASS("Glass", "block.glass.break"),
    THUNDER("Thunder", "entity.lightning_bolt.thunder"),
    BELL("Bell", "block.bell.use"),
    AMETHYST("Amethyst", "block.amethyst_block.chime"),
    FIREWORK("Firework", "entity.firework_rocket.twinkle"),
    TOTEM("Totem", "item.totem.use");

    public final String label, soundId;
    DeathSound(String label, String soundId) { this.label = label; this.soundId = soundId; }
}
