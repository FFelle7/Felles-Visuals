package dev.felle.visuals.music.playback;

public enum TimingSource {
    /** Position comes from the player's published timeline. */
    REPORTED,
    /** The player publishes no timeline, but the song was seen starting, so a local clock is used. */
    ESTIMATED,
    /** Position unknown (no timeline and joined mid-song): synced lyrics must not be shown. */
    NONE;

    public boolean usable() { return this != NONE; }
}
