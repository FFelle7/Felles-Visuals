package dev.felle.visuals.killlab;

/** Particle effects played where the entity dies. A preset combines two. */
public enum DeathEffect {
    NONE("None"),
    SOUL_WISPS("Soul wisps"),
    EMBERS("Ember dissolve"),
    SHATTER("Shatter cubes"),
    DUST("Dust burst"),
    LIGHTNING("Lightning strike"),
    SHOCKWAVE("Shockwave"),
    TOTEM_RINGS("Rising rings"),
    GLITCH("Glitch"),
    CONFETTI("Confetti");

    public final String label;
    DeathEffect(String label) { this.label = label; }
}
