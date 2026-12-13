package dev.felle.visuals.music.config;

public enum HudCorner {
    TOP_CENTER("Top center pill"), TOP_LEFT("Top left"), TOP_RIGHT("Top right"), BOTTOM_RIGHT("Bottom right"), BOTTOM_LEFT("Bottom left");

    public final String label;
    HudCorner(String label) { this.label = label; }
    public boolean right() { return this == TOP_RIGHT || this == BOTTOM_RIGHT; }
    public boolean bottom() { return this == BOTTOM_LEFT || this == BOTTOM_RIGHT; }
    public HudCorner next() { return values()[(ordinal() + 1) % values().length]; }
}
