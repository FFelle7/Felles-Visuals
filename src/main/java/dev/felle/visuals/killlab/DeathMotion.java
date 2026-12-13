package dev.felle.visuals.killlab;

/** How the body moves during the one-second death (vanilla removes the entity afterwards). */
public enum DeathMotion {
    VANILLA("Vanilla fall"),
    DISSOLVE("Turn to dust, top to toe"),
    INSTANT("Instant disappear"),
    COLLAPSE("Collapse"),
    FLOAT("Float away"),
    FREEZE_SHATTER("Freeze & shrink"),
    SINK("Sink into ground"),
    LAUNCH("Launch & flip"),
    SPIN("Spin out");

    public final String label;
    DeathMotion(String label) { this.label = label; }
}
